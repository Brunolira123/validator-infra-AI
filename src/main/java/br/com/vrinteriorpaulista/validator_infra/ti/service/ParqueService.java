package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaPerifericosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PatrimonioResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.ComputadorRef;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ResponsavelDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.ItemGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.Ligacao;
import br.com.vrinteriorpaulista.validator_infra.ti.service.VinculosTi.Dono;
import br.com.vrinteriorpaulista.validator_infra.ti.service.VinculosTi.Retrato;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Bens do escritório além dos computadores: periféricos, monitores e impressoras, lidos do GLPI em lote (sem uma
 * chamada por item), mais o que só o portal guarda (responsável e departamento).
 * <p>
 * Chamadas, todas com o cache de 5 min do GlpiClient: GET /Computer, /Monitor, /Peripheral e /Printer, a lista de
 * ligações (Asset_PeripheralAsset), GET /Infocom e GET /Supplier (nome do fornecedor).
 */
@Service
public class ParqueService {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final List<TipoItem> ORDEM = List.of(TipoItem.COMPUTADOR, TipoItem.MONITOR, TipoItem.PERIFERICO,
            TipoItem.IMPRESSORA);

    private final GlpiClient glpi;
    private final ClassificadorPeriferico classificador;
    private final TipoComputador tipoComputador;
    private final VinculosTi vinculos;
    private final String estadoBaixado;

    public ParqueService(GlpiClient glpi, ClassificadorPeriferico classificador, VinculosTi vinculos,
                         @Value("${app.ti.estado-baixado:Baixado}") String estadoBaixado,
                         TipoComputador tipoComputador) {
        this.tipoComputador = tipoComputador;
        this.glpi = glpi;
        this.classificador = classificador;
        this.vinculos = vinculos;
        this.estadoBaixado = estadoBaixado.trim();
    }

    /**
     * Um bem com o que vem do portal. responsavel é o do item ou, sem ele, o do computador ligado (herdado);
     * departamento segue a regra de {@link DepartamentoResumo} (o periférico ligado segue o computador).
     */
    record Bem(ItemGlpi item, ComputadorRef computador, Dono responsavel, boolean herdado, DepartamentoResumo departamento,
               Aquisicao aquisicao, boolean baixado) {

        /** O responsável do próprio item (não o herdado do computador). */
        Dono proprio() {
            return herdado ? null : responsavel;
        }
    }

    record Parque(boolean fonteDisponivel, Instant atualizadoEm, List<Bem> bens) {

        Bem bem(TipoItem tipo, int id) {
            return bens.stream().filter(b -> b.item().tipoItem() == tipo && b.item().id() == id).findFirst()
                    .orElseThrow(() -> new EntityNotFoundException("Item não encontrado no GLPI"));
        }
    }

    /**
     * Filtros da tela Patrimônio; null = sem filtro.
     *
     * @param departamento id ou nome; "sem" (ou "Sem departamento") para os bens sem departamento
     */
    public record Filtro(String tipo, String departamento, String responsavel, Boolean semPatrimonio) {}

    record TotalPerifericos(int quantidade, BigDecimal valor) {}

    // ---- Periféricos ----

    public ListaPerifericosResponse perifericos(String tipo, Boolean semDono, boolean incluirOcultos) {
        Parque p = carregar();
        List<Bem> doTipo = p.bens().stream()
                .filter(b -> b.item().tipoItem() != TipoItem.COMPUTADOR)
                .filter(b -> tipo == null || tipo.isBlank() || doTipo(b.item(), tipo))
                .filter(b -> semDono == null || semDono == (b.responsavel() == null))
                .toList();
        int ocultos = (int) doTipo.stream().filter(b -> b.item().oculto()).count();
        List<PerifericoDto> itens = doTipo.stream()
                .filter(b -> incluirOcultos || !b.item().oculto())
                .sorted(Comparator.comparing((Bem b) -> b.item().tipo(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(b -> b.item().nome() == null ? "" : b.item().nome(), String.CASE_INSENSITIVE_ORDER))
                .map(ParqueService::dto)
                .toList();
        return new ListaPerifericosResponse(p.fonteDisponivel(), p.atualizadoEm(), itens.size(), ocultos, itens);
    }

    public PerifericoDto periferico(TipoItem tipo, int id) {
        return dto(carregar().bem(tipo, id));
    }

    /** Periféricos ligados ao computador, de _connections da ficha. */
    record DoComputador(List<PerifericoDto> visiveis, int ocultos) {}

    DoComputador doComputador(int computadorId, String computadorNome, String computadorTipo, JsonNode conexoes,
                              Dono responsavelPc, DepartamentoResumo departamento) {
        Map<String, Aquisicao> aquisicoes = aquisicoesOuVazio();
        Retrato retrato = vinculos.carregar();
        List<PerifericoDto> visiveis = new ArrayList<>();
        int ocultos = 0;
        for (TipoItem t : List.of(TipoItem.MONITOR, TipoItem.PERIFERICO, TipoItem.IMPRESSORA)) {
            for (JsonNode n : MapeadorGlpi.itens(conexoes == null ? null : conexoes.path(t.itemtype()))) {
                if (!n.isObject() || n.path("is_deleted").asInt(0) == 1) continue;
                ItemGlpi item = telaDoNotebook(MapeadorItens.item(t, n, classificador), computadorTipo);
                if (item.oculto()) {
                    ocultos++;
                    continue;
                }
                Dono proprio = retrato.dono(t.itemtype(), item.id());
                Bem b = new Bem(item, new ComputadorRef(computadorId, computadorNome),
                        proprio != null ? proprio : responsavelPc, proprio == null && responsavelPc != null, departamento,
                        aquisicoes.get(item.chave()), baixado(item));
                visiveis.add(dto(b));
            }
        }
        return new DoComputador(visiveis, ocultos);
    }

    /** Lista suspensa de tipos de periférico do GLPI. */
    public List<br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi> tiposPeriferico() {
        glpi.exigirConfiguracao();
        return MapeadorGlpi.itens(glpi.tiposPeriferico().dados()).stream()
                .map(t -> new br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi(t.path("id").asInt(0),
                        MapeadorGlpi.texto(t, "name")))
                .filter(t -> t.id() > 0 && t.nome() != null)
                .sorted(Comparator.comparing(br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi::nome,
                        String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    // ---- Patrimônio ----

    public PatrimonioResponse patrimonio(Filtro filtro) {
        Parque p = carregar();
        List<PatrimonioResponse.Item> itens = bensDoPatrimonio(p, filtro).stream()
                .map(ParqueService::itemPatrimonio)
                .toList();
        Map<String, PatrimonioResponse.Total> porTipo = new LinkedHashMap<>();
        for (TipoItem t : ORDEM) {
            List<PatrimonioResponse.Item> doTipo = itens.stream().filter(i -> i.itemtype().equals(t.itemtype())).toList();
            if (!doTipo.isEmpty()) {
                porTipo.put(t.slug(), new PatrimonioResponse.Total(doTipo.size(), soma(doTipo)));
            }
        }
        return new PatrimonioResponse(p.fonteDisponivel(), p.atualizadoEm(),
                new PatrimonioResponse.Totais(itens.size(), soma(itens), porTipo), itens);
    }

    /** Os bens da tela Patrimônio (sem ruído, tela do notebook, baixados e celular em MTP), por tipo e nome. */
    List<Bem> bensDoPatrimonio(Parque p, Filtro filtro) {
        return p.bens().stream()
                .filter(ParqueService::ehBem)
                .filter(b -> casa(b, filtro))
                .sorted(POR_TIPO_E_NOME)
                .toList();
    }

    /** Periféricos, monitores e impressoras ligados ao computador, sem os ocultos e os baixados (termo). */
    List<Bem> ligadosAo(Parque p, int computadorId) {
        return p.bens().stream()
                .filter(b -> b.computador() != null && b.computador().id() == computadorId)
                .filter(ParqueService::ehBem)
                .sorted(POR_TIPO_E_NOME)
                .toList();
    }

    private static final Comparator<Bem> POR_TIPO_E_NOME = Comparator.comparingInt((Bem b) -> ORDEM.indexOf(b.item().tipoItem()))
            .thenComparing(b -> b.item().nome() == null ? "" : b.item().nome(), String.CASE_INSENSITIVE_ORDER);

    /**
     * Os bens sob responsabilidade do colaborador: os dele e os periféricos ligados aos computadores dele que não têm
     * responsável próprio (herdado=true). Sem ocultos, baixados e celular em MTP.
     */
    static List<Bem> doColaborador(Parque p, long colaboradorId) {
        return p.bens().stream()
                .filter(ParqueService::ehBem)
                .filter(b -> b.responsavel() != null && Objects.equals(b.responsavel().colaboradorId(), colaboradorId))
                .sorted(POR_TIPO_E_NOME)
                .toList();
    }

    static boolean ehBem(Bem b) {
        return !b.item().oculto() && !b.baixado() && !b.item().celularUsb();
    }

    public PatrimonioResponse.Item itemPatrimonio(TipoItem tipo, int id) {
        return itemPatrimonio(carregar().bem(tipo, id));
    }

    /** A lista do Patrimônio em CSV para o Excel: UTF-8 com BOM, separador ";", decimal com vírgula, datas dd/MM/aaaa. */
    public String csv(Filtro filtro) {
        PatrimonioResponse r = patrimonio(filtro);
        StringBuilder csv = new StringBuilder("﻿");
        linha(csv, "Item", "ID", "Nome", "Tipo", "Patrimônio", "Responsável", "Documento do responsável",
                "Vínculo", "Departamento", "Origem do departamento", "Estado", "Valor", "Data de compra",
                "Nota fiscal", "Garantia até");
        for (PatrimonioResponse.Item i : r.itens()) {
            linha(csv, TipoItem.doItemtype(i.itemtype()).slug(), String.valueOf(i.id()), i.nome(), i.tipo(), i.patrimonio(),
                    i.responsavel() != null ? i.responsavel().nome() : null,
                    i.responsavel() != null ? i.responsavel().documento() : null,
                    i.responsavel() != null && i.responsavel().vinculo() != null ? i.responsavel().vinculo().name() : null,
                    i.departamento() != null ? i.departamento().nome() : DepartamentoResumo.SEM_DEPARTAMENTO,
                    i.departamento() != null ? i.departamento().origem().name() : null,
                    i.estado(), i.valor() != null ? i.valor().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') : null,
                    i.dataCompra() != null ? i.dataCompra().format(DATA) : null, i.notaFiscal(),
                    i.garantiaAte() != null ? i.garantiaAte().format(DATA) : null);
        }
        return csv.toString();
    }

    /** Para o resumo: periféricos, monitores e impressoras sem o ruído e sem os baixados. */
    TotalPerifericos totalPerifericos() {
        List<Bem> bens = carregar().bens().stream()
                .filter(b -> b.item().tipoItem() != TipoItem.COMPUTADOR)
                .filter(b -> !b.item().oculto() && !b.baixado() && !b.item().celularUsb())
                .toList();
        BigDecimal valor = bens.stream().map(b -> b.aquisicao() != null ? b.aquisicao().valor() : null)
                .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new TotalPerifericos(bens.size(), valor);
    }

    /** Monitores (e o que mais estiver em app.ti.alertas.sem-patrimonio-tipos) para o alerta de sem patrimônio. */
    List<Bem> bensSemComputador() {
        return carregar().bens().stream()
                .filter(b -> b.item().tipoItem() != TipoItem.COMPUTADOR)
                .filter(b -> !b.item().oculto() && !b.baixado() && !b.item().celularUsb())
                .toList();
    }

    // ---- Carga ----

    Parque carregar() {
        glpi.exigirConfiguracao();
        DadoGlpi<JsonNode> computadores = glpi.computadores(); // sem ele, 503
        boolean fonte = computadores.fonteDisponivel();
        Instant em = computadores.atualizadoEm();

        List<ItemGlpi> itens = new ArrayList<>(MapeadorItens.itens(TipoItem.COMPUTADOR, computadores.dados(), classificador,
                tipoComputador));
        for (TipoItem t : List.of(TipoItem.MONITOR, TipoItem.PERIFERICO, TipoItem.IMPRESSORA)) {
            Lido l = ler(() -> glpi.itens(t.itemtype()));
            fonte &= l.fonte();
            em = maisAntigo(em, l.em());
            itens.addAll(MapeadorItens.itens(t, l.dados(), classificador));
        }
        Lido ligacoes = ler(glpi::ligacoes);
        Lido infocoms = ler(glpi::infocoms);
        Lido fornecedores = ler(glpi::fornecedores);
        fonte &= ligacoes.fonte() && infocoms.fonte() && fornecedores.fonte();
        em = maisAntigo(maisAntigo(em, ligacoes.em()), infocoms.em());

        Map<String, Ligacao> ligadoA = MapeadorItens.ligacoes(ligacoes.dados());
        Map<String, Aquisicao> aquisicoes = MapeadorItens.aquisicoes(infocoms.dados(), nomes(fornecedores.dados()));
        Retrato retrato = vinculos.carregar();

        Map<Integer, ItemGlpi> pcs = new HashMap<>();
        itens.stream().filter(i -> i.tipoItem() == TipoItem.COMPUTADOR).forEach(i -> pcs.put(i.id(), i));

        List<Bem> bens = new ArrayList<>();
        for (ItemGlpi lido : itens) {
            ItemGlpi i = lido;
            String itemtype = i.tipoItem().itemtype();
            Dono proprio = retrato.dono(itemtype, i.id());
            if (i.tipoItem() == TipoItem.COMPUTADOR) {
                bens.add(new Bem(i, null, proprio, false, retrato.departamento(itemtype, i.id(), proprio),
                        aquisicoes.get(i.chave()), baixado(i)));
                continue;
            }
            Ligacao l = ligadoA.get(i.chave());
            ItemGlpi pc = l != null ? pcs.get(l.computadorId()) : null;
            i = telaDoNotebook(i, pc != null ? pc.tipo() : null);
            ComputadorRef ref = l == null ? null : new ComputadorRef(l.computadorId(), pc != null ? pc.nome() : null);
            Dono doPc = pc != null ? retrato.dono(TipoItem.COMPUTADOR.itemtype(), pc.id()) : null;
            // o periférico ligado segue o departamento do computador
            DepartamentoResumo departamento = pc != null
                    ? retrato.departamento(TipoItem.COMPUTADOR.itemtype(), pc.id(), doPc)
                    : retrato.departamento(itemtype, i.id(), proprio);
            bens.add(new Bem(i, ref, proprio != null ? proprio : doPc, proprio == null && doPc != null, departamento,
                    aquisicoes.get(i.chave()), baixado(i)));
        }
        return new Parque(fonte, em, bens);
    }

    private record Lido(JsonNode dados, boolean fonte, Instant em) {}

    /** Uma lista que falhou sem cache não derruba a tela: vem vazia, com fonteDisponivel=false. */
    private static Lido ler(java.util.function.Supplier<DadoGlpi<JsonNode>> leitura) {
        try {
            DadoGlpi<JsonNode> d = leitura.get();
            return new Lido(d.dados(), d.fonteDisponivel(), d.atualizadoEm());
        } catch (ServicoIndisponivelException e) {
            return new Lido(null, false, null);
        }
    }

    private Map<String, Aquisicao> aquisicoesOuVazio() {
        try {
            DadoGlpi<JsonNode> fornecedores = glpi.fornecedores();
            return MapeadorItens.aquisicoes(glpi.infocoms().dados(), nomes(fornecedores.dados()));
        } catch (ServicoIndisponivelException e) {
            return Map.of();
        }
    }

    private static Map<Integer, String> nomes(JsonNode lista) {
        Map<Integer, String> nomes = new HashMap<>();
        for (JsonNode f : MapeadorGlpi.itens(lista)) {
            String nome = MapeadorGlpi.texto(f, "name");
            if (f.path("id").asInt(0) > 0 && nome != null) nomes.put(f.path("id").asInt(), nome);
        }
        return nomes;
    }

    /** Monitor ligado a um notebook com fabricante de painel e série zerada: oculto como "tela do notebook". */
    private ItemGlpi telaDoNotebook(ItemGlpi i, String tipoComputador) {
        return i.tipoItem() == TipoItem.MONITOR && !i.oculto()
                && classificador.telaDoNotebook(tipoComputador, i.fabricante(), i.serie()) ? i.telaDoNotebook() : i;
    }

    boolean baixado(ItemGlpi i) {
        return i.estado() != null && i.estado().equalsIgnoreCase(estadoBaixado);
    }

    // ---- Apoio ----

    static PerifericoDto dto(Bem b) {
        ItemGlpi i = b.item();
        return new PerifericoDto(i.id(), i.tipoItem().itemtype(), i.tipo(), i.tipoOrigem(), i.nome(), i.fabricante(),
                i.modelo(), i.serie(), i.patrimonio(), i.estado(), b.computador(), responsavel(b.responsavel()),
                b.herdado(), b.departamento(), b.departamento(), i.origem(), b.aquisicao(), i.oculto(), i.motivoOculto(),
                i.serieNaoInformada());
    }

    private static PatrimonioResponse.Item itemPatrimonio(Bem b) {
        ItemGlpi i = b.item();
        Aquisicao a = b.aquisicao();
        return new PatrimonioResponse.Item(i.tipoItem().itemtype(), i.id(), i.nome(), i.tipo(), i.tipoOriginal(), i.patrimonio(),
                responsavel(b.responsavel()), b.herdado(), b.departamento(), b.departamento(), i.estado(),
                a != null ? a.valor() : null,
                a != null ? a.dataCompra() : null, a != null ? a.notaFiscal() : null, a != null ? a.garantiaAte() : null);
    }

    static ResponsavelDto responsavel(Dono d) {
        return d == null ? null : d.dto();
    }

    /** tipo do filtro: computador/monitor/periferico/impressora, o itemtype ou o tipo do bem (Mouse, Notebook). */
    private static boolean doTipo(ItemGlpi i, String tipo) {
        String t = tipo.trim();
        return i.tipoItem().slug().equalsIgnoreCase(t) || i.tipoItem().itemtype().equalsIgnoreCase(t)
                || (i.tipo() != null && i.tipo().equalsIgnoreCase(t));
    }

    private static boolean casa(Bem b, Filtro f) {
        if (f == null) return true;
        if (f.tipo() != null && !f.tipo().isBlank() && !doTipo(b.item(), f.tipo())) return false;
        if (f.departamento() != null && !f.departamento().isBlank() && !doDepartamento(b.departamento(), f.departamento())) {
            return false;
        }
        if (f.responsavel() != null && !f.responsavel().isBlank()
                && (b.responsavel() == null || !normal(b.responsavel().nome()).contains(normal(f.responsavel())))) {
            return false;
        }
        if (f.semPatrimonio() != null) {
            boolean sem = b.item().patrimonio() == null || b.item().patrimonio().isBlank();
            if (sem != f.semPatrimonio()) return false;
        }
        return true;
    }

    /** id, nome (sem maiúsculas nem acentos) ou "sem"/"Sem departamento" para os sem departamento. */
    static boolean doDepartamento(DepartamentoResumo d, String filtro) {
        String s = filtro.trim();
        if (normal(s).equals("sem") || normal(s).equals(normal(DepartamentoResumo.SEM_DEPARTAMENTO))) {
            return d == null;
        }
        return d != null && (String.valueOf(d.id()).equals(s) || normal(d.nome()).equals(normal(s)));
    }

    static String normal(String s) {
        return s == null ? "" : ClassificadorSoftware.semAcento(s.trim()).toLowerCase(Locale.ROOT);
    }

    private static BigDecimal soma(List<PatrimonioResponse.Item> itens) {
        return itens.stream().map(PatrimonioResponse.Item::valor).filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void linha(StringBuilder csv, String... campos) {
        for (int i = 0; i < campos.length; i++) {
            if (i > 0) csv.append(';');
            csv.append(celula(campos[i]));
        }
        csv.append("\r\n");
    }

    /** Aspas quando precisa; fórmula (=, +, -, @) vira texto com um apóstrofo, para o Excel não executar. */
    static String celula(String valor) {
        if (valor == null) return "";
        String v = valor;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 && !v.matches("-?\\d+(,\\d+)?")) {
            v = "'" + v;
        }
        if (v.contains(";") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static Instant maisAntigo(Instant a, Instant b) {
        if (a == null) return b;
        return b != null && b.isBefore(a) ? b : a;
    }
}
