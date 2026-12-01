package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Cadastro manual de periféricos (teclado, mouse, headset, nobreak, dock, webcam, cadeira, celular corporativo) e de
 * monitores, gravado no GLPI: o item, o tipo (PeripheralType), o fabricante e o modelo (criados se não existirem),
 * a ligação ao computador e o patrimônio como no editor da 1.11. Nada é apagado no GLPI: para dar baixa, mude o
 * estado para Baixado. Desvincular apaga só a ligação.
 */
@Service
public class PerifericoService {

    private static final Set<String> CAMPOS_CADASTRO = Set.of("tipo", "nome", "fabricante", "modelo", "serie");
    private static final Set<String> CAMPOS_PATRIMONIO = Set.of("patrimonio", "estadoId", "colaboradorId", "responsavel",
            "responsavelDesde", "responsavelObservacao", "responsavelDocumento", "responsavelVinculo", "aquisicao");

    private final GlpiClient glpi;
    private final ParqueService parque;
    private final PatrimonioService patrimonio;

    public PerifericoService(GlpiClient glpi, ParqueService parque, PatrimonioService patrimonio) {
        this.glpi = glpi;
        this.parque = parque;
        this.patrimonio = patrimonio;
    }

    /** POST /api/ti/perifericos. tipo "Monitor" cria um Monitor; qualquer outro, um Peripheral. */
    public PerifericoDto criar(JsonNode corpo) {
        glpi.exigirConfiguracao();
        exigirObjeto(corpo);
        conferirCampos(corpo, true);
        String tipo = obrigatorio(corpo, "tipo", 80);
        String nome = obrigatorio(corpo, "nome", 255);
        String fabricante = texto(corpo, "fabricante", 255);
        String modelo = texto(corpo, "modelo", 255);
        String serie = texto(corpo, "serie", 255);
        Integer computadorId = computadorId(corpo, false);
        TipoItem t = "monitor".equalsIgnoreCase(tipo) ? TipoItem.MONITOR : TipoItem.PERIFERICO;
        if (computadorId != null) {
            glpi.computadorAtual(computadorId); // 404 antes de criar qualquer coisa
        }

        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", nome);
        if (t == TipoItem.PERIFERICO) {
            input.put("peripheraltypes_id", glpi.cadastroPorNome("PeripheralType", tipo, "o tipo de periférico"));
        }
        if (fabricante != null) input.put("manufacturers_id", glpi.cadastroPorNome("Manufacturer", fabricante, "o fabricante"));
        if (modelo != null) input.put(t.campoModelo(), glpi.cadastroPorNome(t.modeloItemtype(), modelo, "o modelo"));
        if (serie != null) input.put("serial", serie);
        input.put("is_dynamic", 0);
        int id = glpi.criarItem(t.itemtype(), input);
        patrimonio.auditar(t.itemtype(), id, "cadastro", null, tipo + " · " + nome);

        if (computadorId != null) {
            glpi.vincular(t.itemtype(), id, computadorId);
            patrimonio.auditar(t.itemtype(), id, "computador", null, nomeDoComputador(computadorId));
        }
        ObjectNode doPatrimonio = soPatrimonio(corpo);
        if (!doPatrimonio.isEmpty()) {
            patrimonio.aplicar(t, id, doPatrimonio);
        }
        glpi.invalidarItem(t.itemtype(), id);
        return parque.periferico(t, id);
    }

    /** PUT /api/ti/perifericos/{id}: cadastro (nome, tipo, fabricante, modelo, série) e patrimônio, parcial. */
    public PerifericoDto atualizar(TipoItem t, int id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        exigirTipoDePeriferico(t);
        exigirObjeto(corpo);
        conferirCampos(corpo, false);
        JsonNode atual = glpi.itemAtual(t.itemtype(), id); // 404
        PerifericoDto antes = parque.periferico(t, id);

        Map<String, Object> input = new LinkedHashMap<>();
        record Mudanca(String campo, String de, String para) {}
        List<Mudanca> mudancas = new java.util.ArrayList<>();
        if (corpo.has("nome")) {
            String para = obrigatorio(corpo, "nome", 255);
            if (!Objects.equals(MapeadorGlpi.texto(atual, "name"), para)) {
                input.put("name", para);
                mudancas.add(new Mudanca("nome", MapeadorGlpi.texto(atual, "name"), para));
            }
        }
        if (corpo.has("serie")) {
            String para = texto(corpo, "serie", 255);
            if (!Objects.equals(MapeadorGlpi.texto(atual, "serial"), para)) {
                input.put("serial", para == null ? "" : para);
                mudancas.add(new Mudanca("serie", MapeadorGlpi.texto(atual, "serial"), para));
            }
        }
        if (corpo.has("tipo")) {
            if (t != TipoItem.PERIFERICO) throw new IllegalArgumentException("tipo só vale para periférico");
            String para = obrigatorio(corpo, "tipo", 80);
            if (!para.equalsIgnoreCase(antes.tipo()) || antes.tipoOrigem() == PerifericoDto.OrigemTipo.NOME) {
                input.put("peripheraltypes_id", glpi.cadastroPorNome("PeripheralType", para, "o tipo de periférico"));
                mudancas.add(new Mudanca("tipo", antes.tipo(), para));
            }
        }
        dropdown(corpo, "fabricante", "Manufacturer", "manufacturers_id", "o fabricante", antes.fabricante(), input,
                (de, para) -> mudancas.add(new Mudanca("fabricante", de, para)));
        dropdown(corpo, "modelo", t.modeloItemtype(), t.campoModelo(), "o modelo", antes.modelo(), input,
                (de, para) -> mudancas.add(new Mudanca("modelo", de, para)));

        try {
            if (!input.isEmpty()) {
                glpi.atualizarItem(t.itemtype(), id, input);
                mudancas.forEach(m -> patrimonio.auditar(t.itemtype(), id, m.campo(), m.de(), m.para()));
            }
        } finally {
            glpi.invalidarItem(t.itemtype(), id);
        }
        ObjectNode doPatrimonio = soPatrimonio(corpo);
        if (!doPatrimonio.isEmpty()) {
            patrimonio.aplicar(t, id, doPatrimonio);
        }
        return parque.periferico(t, id);
    }

    /** PUT /api/ti/perifericos/{id}/vinculo: { "computadorId": 12 } troca de computador, null desvincula. */
    public PerifericoDto vincular(TipoItem t, int id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        exigirTipoDePeriferico(t);
        exigirObjeto(corpo);
        for (String campo : corpo.propertyNames()) {
            if (!campo.equals("computadorId")) throw new IllegalArgumentException("Campo desconhecido: " + campo);
        }
        Integer para = computadorId(corpo, true);
        glpi.itemAtual(t.itemtype(), id); // 404
        if (para != null) glpi.computadorAtual(para); // 404

        List<JsonNode> atuais = glpi.ligacoesDoItem(t.itemtype(), id);
        Integer de = atuais.isEmpty() ? null : atuais.get(0).path("items_id_asset").asInt();
        try {
            if (para == null) {
                for (JsonNode l : atuais) glpi.desvincular(l.path("id").asInt());
            } else if (atuais.isEmpty()) {
                glpi.vincular(t.itemtype(), id, para);
            } else if (!para.equals(de) || atuais.size() > 1) {
                glpi.moverVinculo(atuais.get(0).path("id").asInt(), para);
                for (JsonNode extra : atuais.subList(1, atuais.size())) glpi.desvincular(extra.path("id").asInt());
            }
        } finally {
            glpi.invalidarItem(t.itemtype(), id);
        }
        if (!Objects.equals(de, para)) {
            patrimonio.auditar(t.itemtype(), id, "computador", de == null ? null : nomeDoComputador(de),
                    para == null ? null : nomeDoComputador(para));
        }
        return parque.periferico(t, id);
    }

    // ---- Apoio ----

    private interface Registro {
        void mudou(String de, String para);
    }

    private void dropdown(JsonNode corpo, String campo, String itemtype, String campoGlpi, String oQue, String atual,
                          Map<String, Object> input, Registro registro) {
        if (!corpo.has(campo)) return;
        String para = texto(corpo, campo, 255);
        if (para == null) {
            if (atual != null) {
                input.put(campoGlpi, 0);
                registro.mudou(atual, null);
            }
        } else if (atual == null || !atual.trim().equalsIgnoreCase(para)) {
            input.put(campoGlpi, glpi.cadastroPorNome(itemtype, para, oQue));
            registro.mudou(atual, para);
        }
    }

    private String nomeDoComputador(int id) {
        try {
            for (JsonNode c : MapeadorGlpi.itens(glpi.computadores().dados())) {
                if (c.path("id").asInt(0) == id) {
                    String nome = MapeadorGlpi.texto(c, "name");
                    return nome != null ? nome : "#" + id;
                }
            }
        } catch (RuntimeException e) {
            // sem a lista, a auditoria fica com o id
        }
        return "#" + id;
    }

    private static void exigirTipoDePeriferico(TipoItem t) {
        if (t == TipoItem.COMPUTADOR) {
            throw new IllegalArgumentException("Use itemtype Peripheral, Monitor ou Printer");
        }
    }

    private static void exigirObjeto(JsonNode corpo) {
        if (corpo == null || !corpo.isObject()) {
            throw new IllegalArgumentException("Envie um objeto JSON");
        }
    }

    private static void conferirCampos(JsonNode corpo, boolean novo) {
        for (String campo : corpo.propertyNames()) {
            boolean conhecido = CAMPOS_CADASTRO.contains(campo) || CAMPOS_PATRIMONIO.contains(campo)
                    || (novo && campo.equals("computadorId"));
            if (!conhecido) throw new IllegalArgumentException("Campo desconhecido: " + campo);
        }
    }

    private static ObjectNode soPatrimonio(JsonNode corpo) {
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        for (String campo : CAMPOS_PATRIMONIO) {
            if (corpo.has(campo)) n.set(campo, corpo.get(campo));
        }
        return n;
    }

    private static Integer computadorId(JsonNode corpo, boolean obrigatorio) {
        if (!corpo.has("computadorId")) {
            if (obrigatorio) throw new IllegalArgumentException("Informe computadorId (ou null para desvincular)");
            return null;
        }
        JsonNode v = corpo.get("computadorId");
        if (v.isNull()) return null;
        if (!v.isIntegralNumber() || v.asLong() <= 0 || v.asLong() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("computadorId deve ser o id do computador no GLPI");
        }
        return v.asInt();
    }

    private static String obrigatorio(JsonNode corpo, String campo, int max) {
        String v = texto(corpo, campo, max);
        if (v == null) throw new IllegalArgumentException("Informe " + campo);
        return v;
    }

    private static String texto(JsonNode corpo, String campo, int max) {
        JsonNode v = corpo.get(campo);
        if (v == null || v.isNull()) return null;
        if (!v.isString()) throw new IllegalArgumentException(campo + " deve ser texto");
        String s = v.stringValue().trim();
        if (s.length() > max) throw new IllegalArgumentException(campo + " aceita até " + max + " caracteres");
        return s.isEmpty() ? null : s;
    }
}
