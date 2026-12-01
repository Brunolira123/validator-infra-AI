package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemCadastro;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemTipo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Itens do GLPI (Computer, Monitor, Peripheral, Printer) como vêm nas listas em lote ou em _connections, com
 * expand_dropdowns; infocoms e ligações em lote. Classe pura.
 */
final class MapeadorItens {

    private MapeadorItens() {
    }

    static final String RUIDO = "ruído do agente";
    static final String TELA_DO_NOTEBOOK = "tela do notebook";

    /**
     * O que o portal usa de qualquer bem do GLPI.
     *
     * @param motivoOculto      null = visível; senão "ruído do agente" ou "tela do notebook"
     * @param serieNaoInformada só em monitores: série vazia ou só de zeros (o agente não leu a etiqueta)
     * @param tipoOriginal      só em computadores: o tipo do GLPI quando era o da dock e virou "Notebook"; senão null
     */
    record ItemGlpi(TipoItem tipoItem, int id, String nome, String tipo, OrigemTipo tipoOrigem, String fabricante,
                    String modelo, String serie, String patrimonio, String estado, OrigemCadastro origem,
                    String motivoOculto, boolean celularUsb, boolean serieNaoInformada, String tipoOriginal) {

        ItemGlpi(TipoItem tipoItem, int id, String nome, String tipo, OrigemTipo tipoOrigem, String fabricante,
                 String modelo, String serie, String patrimonio, String estado, OrigemCadastro origem,
                 String motivoOculto, boolean celularUsb, boolean serieNaoInformada) {
            this(tipoItem, id, nome, tipo, tipoOrigem, fabricante, modelo, serie, patrimonio, estado, origem, motivoOculto,
                    celularUsb, serieNaoInformada, null);
        }

        String chave() {
            return MapeadorItens.chave(tipoItem.itemtype(), id);
        }

        boolean oculto() {
            return motivoOculto != null;
        }

        /** A tela embutida do notebook, que o agente cria como monitor: não é bem nem periférico. */
        ItemGlpi telaDoNotebook() {
            return new ItemGlpi(tipoItem, id, nome, tipo, tipoOrigem, fabricante, modelo, serie, patrimonio, estado, origem,
                    TELA_DO_NOTEBOOK, celularUsb, false, tipoOriginal);
        }
    }

    record Ligacao(int id, int computadorId, boolean dinamica) {}

    static String chave(String itemtype, int id) {
        return itemtype + "#" + id;
    }

    static ItemGlpi item(TipoItem t, JsonNode n, ClassificadorPeriferico classificador) {
        return item(t, n, classificador, TipoComputador.padrao());
    }

    static ItemGlpi item(TipoItem t, JsonNode n, ClassificadorPeriferico classificador, TipoComputador tipoComputador) {
        String nome = MapeadorGlpi.texto(n, "name");
        boolean agente = n.path("is_dynamic").asInt(0) == 1;
        String tipo;
        String tipoOriginal = null;
        OrigemTipo origemTipo = OrigemTipo.GLPI;
        switch (t) {
            case COMPUTADOR -> {
                TipoComputador.Tipo tc = tipoComputador.tipo(MapeadorGlpi.texto(n, "computertypes_id"));
                tipo = tc.tipo();
                tipoOriginal = tc.tipoOriginal();
            }
            case MONITOR -> tipo = "Monitor";
            case IMPRESSORA -> tipo = "Impressora";
            default -> {
                tipo = textoDeDropdown(n, "peripheraltypes_id");
                if (tipo == null) {
                    tipo = ClassificadorPeriferico.tipoPorNome(nome);
                    origemTipo = OrigemTipo.NOME;
                }
            }
        }
        boolean ruido = t == TipoItem.PERIFERICO && classificador.oculto(nome, agente);
        String serie = MapeadorGlpi.texto(n, "serial");
        return new ItemGlpi(t, n.path("id").asInt(0), nome, tipo, origemTipo, textoDeDropdown(n, "manufacturers_id"),
                textoDeDropdown(n, t.campoModelo()), serie, MapeadorGlpi.texto(n, "otherserial"),
                textoDeDropdown(n, "states_id"), agente ? OrigemCadastro.AGENTE : OrigemCadastro.MANUAL,
                ruido ? RUIDO : null, t == TipoItem.PERIFERICO && ClassificadorPeriferico.celularUsb(nome, agente),
                t == TipoItem.MONITOR && ClassificadorPeriferico.serieNaoInformada(serie), tipoOriginal);
    }

    /** Lista em lote: sem templates e sem os da lixeira. */
    static List<ItemGlpi> itens(TipoItem t, JsonNode lote, ClassificadorPeriferico classificador) {
        return itens(t, lote, classificador, TipoComputador.padrao());
    }

    static List<ItemGlpi> itens(TipoItem t, JsonNode lote, ClassificadorPeriferico classificador,
                                TipoComputador tipoComputador) {
        return MapeadorGlpi.itens(lote).stream()
                .filter(n -> n.isObject() && n.path("is_template").asInt(0) != 1 && n.path("is_deleted").asInt(0) != 1)
                .map(n -> item(t, n, classificador, tipoComputador))
                .filter(i -> i.id() > 0)
                .toList();
    }

    /** Infocoms em lote por chave itemtype#id, com o fornecedor (que vem como id) trocado pelo nome. */
    static Map<String, Aquisicao> aquisicoes(JsonNode lote, Map<Integer, String> fornecedores) {
        Map<String, Aquisicao> porItem = new HashMap<>();
        for (JsonNode inf : MapeadorGlpi.itens(lote)) {
            String itemtype = MapeadorGlpi.texto(inf, "itemtype");
            int id = inf.path("items_id").asInt(0);
            if (itemtype == null || id <= 0) continue;
            Aquisicao a = MapeadorGlpi.aquisicao(inf);
            Integer fornecedor = MapeadorGlpi.inteiro(inf, "suppliers_id");
            String nomeFornecedor = fornecedor != null && fornecedor > 0
                    ? fornecedores.getOrDefault(fornecedor, "#" + fornecedor) : null;
            porItem.put(chave(itemtype, id), new Aquisicao(a.dataCompra(), nomeFornecedor, a.notaFiscal(), a.valor(),
                    a.garantiaInicio(), a.garantiaMeses(), a.garantiaVitalicia(), a.garantiaAte()));
        }
        return porItem;
    }

    /** Ligação de cada periférico/monitor/impressora ao seu computador, por chave itemtype#id. */
    static Map<String, Ligacao> ligacoes(JsonNode normalizadas) {
        Map<String, Ligacao> porItem = new HashMap<>();
        for (JsonNode l : MapeadorGlpi.itens(normalizadas)) {
            if (!"Computer".equals(l.path("itemtype_asset").asString(""))) continue;
            int computador = l.path("items_id_asset").asInt(0);
            int item = l.path("items_id_peripheral").asInt(0);
            if (computador <= 0 || item <= 0) continue;
            porItem.putIfAbsent(chave(l.path("itemtype_peripheral").asString(""), item),
                    new Ligacao(l.path("id").asInt(0), computador, l.path("is_dynamic").asInt(0) == 1));
        }
        return porItem;
    }

    /** Com expand_dropdowns o dropdown vem como texto; sem ele (0 ou id), não há nome para mostrar. */
    private static String textoDeDropdown(JsonNode n, String campo) {
        JsonNode v = n.get(campo);
        return v != null && v.isString() ? MapeadorGlpi.texto(n, campo) : null;
    }
}
