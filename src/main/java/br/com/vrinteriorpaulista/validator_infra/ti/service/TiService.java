package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.BuscaSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EquipamentoResumoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.OrigemEvento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.TipoEvento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaEquipamentosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ResponsavelDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ResumoTiResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.VisaoGeralSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Departamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Bem;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Parque;
import br.com.vrinteriorpaulista.validator_infra.ti.service.VinculosTi.Dono;
import br.com.vrinteriorpaulista.validator_infra.ti.service.VinculosTi.Retrato;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Monta lista, ficha, alertas, softwares e o resumo a partir do GLPI, mais o que só o portal guarda (responsável,
 * mesa e sala).
 * <p>
 * Lista (sem cache): GET /Computer, GET /Item_OperatingSystem (SO de todos), GET /DeviceFirmware (BIOS de todos) e
 * GET /Computer/{id} de cada computador, este necessário porque disco, garantia e softwares, de que os alertas
 * dependem, só vêm nele. Antivírus, histórico e monitores só na ficha. Cada resposta tem cache de 5 min.
 */
@Service
public class TiService {

    static final int BUSCA_MINIMA = 2;
    static final int EVENTOS_NA_FICHA = 20;
    static final int ANOS_PARA_TROCA = 5;
    /** Evento do GLPI tão perto de uma alteração do portal é a mesma gravação, vista do outro lado. */
    private static final Duration MESMA_GRAVACAO = Duration.ofMinutes(5);

    private static final Comparator<String> POR_NOME = Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER);

    private final GlpiClient glpi;
    private final MapeadorGlpi mapeador;
    private final RegrasAlerta regras;
    private final VinculosTi vinculos;
    private final DepartamentoRepository departamentos;
    private final AlteracaoRepository alteracoes;
    private final ParqueService parque;
    private final int garantiaDias;
    private final Clock clock;

    public TiService(GlpiClient glpi, MapeadorGlpi mapeador, RegrasAlerta regras, VinculosTi vinculos,
                     DepartamentoRepository departamentos, AlteracaoRepository alteracoes, ParqueService parque,
                     @Value("${app.ti.alertas.garantia-dias:60}") int garantiaDias,
                     @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso) {
        this.glpi = glpi;
        this.mapeador = mapeador;
        this.regras = regras;
        this.vinculos = vinculos;
        this.departamentos = departamentos;
        this.alteracoes = alteracoes;
        this.parque = parque;
        this.garantiaDias = garantiaDias;
        this.clock = Clock.system(ZoneId.of(fuso));
    }

    public ListaEquipamentosResponse listar() {
        Carga carga = carregar();
        return new ListaEquipamentosResponse(carga.fonteDisponivel(), carga.atualizadoEm(),
                carga.itens().stream().map(a -> a.resumo(hoje())).toList());
    }

    public FichaEquipamentoResponse ficha(int id, boolean incluirSistema) {
        glpi.exigirConfiguracao();
        DadoGlpi<FichaGlpi> dado = glpi.ficha(id);
        Firmwares firmwares = firmwares();
        EquipamentoGlpi e = mapeador.mapear(dado.dados().computador(), dado.dados(), firmwares.porId());
        Avaliado avaliado = avaliar(e, vinculos.carregar(), LocalDateTime.now(clock));

        List<Software> todos = e.softwares();
        List<Software> visiveis = incluirSistema ? todos : todos.stream().filter(s -> !mapeador.oculto(s)).toList();
        ParqueService.DoComputador perifericos = parque.doComputador(e.id(), e.nome(), e.tipo(),
                dado.dados().computador().path("_connections"), avaliado.responsavel(), avaliado.departamento());
        return new FichaEquipamentoResponse(dado.fonteDisponivel() && firmwares.fonteDisponivel(), dado.atualizadoEm(),
                avaliado.resumo(hoje()), estadoId(e.estado()), e.hardware(),
                e.discos().stream().filter(MapeadorGlpi::volumeDaFicha).toList(),
                e.discos().stream().filter(v -> !MapeadorGlpi.volumeDaFicha(v)).toList(),
                e.sistemaOperacional(), e.antivirus(), e.rede(), e.aquisicao(), visiveis, todos.size() - visiveis.size(),
                contagemPorGrupo(visiveis), mapeador.classificador().gruposQueImportam(),
                historico(e, avaliado.responsavel()), perifericos.visiveis(), perifericos.ocultos());
    }

    public AlertasResponse alertas() {
        Carga carga = carregar();
        Map<TipoAlerta, List<AlertasResponse.Ocorrencia>> porTipo = new EnumMap<>(TipoAlerta.class);
        for (Avaliado a : carga.itens()) {
            for (AlertaTi alerta : a.alertas()) {
                porTipo.computeIfAbsent(alerta.tipo(), t -> new ArrayList<>()).add(new AlertasResponse.Ocorrencia(
                        a.equipamento().id(), a.equipamento().nome(), a.equipamento().usuario(), alerta.nivel(),
                        alerta.mensagem(), "Computer"));
            }
        }
        boolean fonte = carga.fonteDisponivel();
        try {
            for (ParqueService.Bem b : parque.bensSemComputador()) {
                for (AlertaTi alerta : alertasSemComputador(b)) {
                    porTipo.computeIfAbsent(alerta.tipo(), t -> new ArrayList<>()).add(new AlertasResponse.Ocorrencia(
                            b.item().id(), b.item().nome(), null, alerta.nivel(), alerta.mensagem(),
                            b.item().tipoItem().itemtype()));
                }
            }
        } catch (ServicoIndisponivelException ex) {
            fonte = false;
        }
        List<AlertasResponse.Grupo> grupos = porTipo.entrySet().stream()
                .map(g -> new AlertasResponse.Grupo(g.getKey(),
                        g.getValue().stream().map(AlertasResponse.Ocorrencia::nivel).max(Comparator.naturalOrder()).orElseThrow(),
                        g.getValue().size(),
                        List.copyOf(g.getValue())))
                .sorted(Comparator.comparing(AlertasResponse.Grupo::nivel).reversed()
                        .thenComparing(AlertasResponse.Grupo::tipo))
                .toList();
        return new AlertasResponse(fonte, carga.atualizadoEm(), grupos);
    }

    /**
     * Monitores (e o que mais estiver em app.ti.alertas.sem-patrimonio-tipos): o alerta de sem patrimônio; e o monitor
     * sem número de série, que some quando a série é preenchida pelo editor.
     */
    private List<AlertaTi> alertasSemComputador(Bem b) {
        List<AlertaTi> doBem = new ArrayList<>();
        if (regras.semPatrimonioAlemDeComputador()) {
            regras.semPatrimonio(b.item().tipoItem().itemtype(), b.item().patrimonio()).ifPresent(doBem::add);
        }
        if (b.item().serieNaoInformada()) {
            doBem.add(RegrasAlerta.MONITOR_SEM_SERIE);
        }
        return doBem;
    }

    /**
     * O parque inteiro (ParqueService) com os alertas de cada bem: dos computadores, os da lista (disco, coleta,
     * garantia...); dos outros, sem patrimônio e monitor sem série. Para a tela de colaboradores.
     */
    record Situacao(Parque parque, Map<ResponsavelId, List<AlertaTi>> alertas, boolean fonteDisponivel) {

        List<AlertaTi> de(Bem b) {
            return alertas.getOrDefault(new ResponsavelId(b.item().tipoItem().itemtype(), b.item().id()), List.of());
        }
    }

    Situacao situacao() {
        Parque p = parque.carregar();
        Map<ResponsavelId, List<AlertaTi>> alertas = new HashMap<>();
        boolean fonte = p.fonteDisponivel();
        try {
            Carga carga = carregar();
            fonte &= carga.fonteDisponivel();
            carga.itens().forEach(a -> alertas.put(ResponsavelId.computador(a.equipamento().id()), a.alertas()));
        } catch (ServicoIndisponivelException e) {
            fonte = false;
        }
        for (Bem b : p.bens()) {
            if (b.item().tipoItem() != TipoItem.COMPUTADOR && ParqueService.ehBem(b)) {
                alertas.put(new ResponsavelId(b.item().tipoItem().itemtype(), b.item().id()), alertasSemComputador(b));
            }
        }
        return new Situacao(p, alertas, fonte);
    }

    public BuscaSoftwaresResponse buscarSoftwares(String busca, boolean incluirSistema) {
        String termo = busca == null ? "" : busca.trim();
        if (termo.length() < BUSCA_MINIMA) {
            throw new IllegalArgumentException("Informe ao menos " + BUSCA_MINIMA + " caracteres na busca");
        }
        String termoMinusculo = termo.toLowerCase(Locale.ROOT);
        Carga carga = carregar();
        record Achado(Avaliado a, Software s, String chave) {}
        List<Achado> achados = new ArrayList<>();
        for (Avaliado a : carga.itens()) {
            if (a.equipamento().softwares() == null) continue;
            for (Software s : a.equipamento().softwares()) {
                if (!incluirSistema && mapeador.oculto(s)) continue;
                if (s.nome().toLowerCase(Locale.ROOT).contains(termoMinusculo)) {
                    achados.add(new Achado(a, s, ClassificadorSoftware.chavePrograma(s.nome())));
                }
            }
        }
        Map<String, String> maisNova = new HashMap<>();
        for (Achado x : achados) {
            if (x.s().versao() == null) continue;
            maisNova.merge(x.chave(), x.s().versao(),
                    (atual, nova) -> ClassificadorSoftware.VERSOES.compare(nova, atual) > 0 ? nova : atual);
        }
        List<BuscaSoftwaresResponse.Ocorrencia> itens = achados.stream().map(x -> {
            EquipamentoGlpi e = x.a().equipamento();
            String topo = maisNova.get(x.chave());
            boolean antiga = x.s().versao() != null && topo != null && ClassificadorSoftware.VERSOES.compare(x.s().versao(), topo) < 0;
            return new BuscaSoftwaresResponse.Ocorrencia(e.id(), e.nome(), e.usuario(), nomeResponsavel(x.a()),
                    x.s().nome(), ClassificadorSoftware.nomePrograma(x.s().nome()), x.s().versao(), x.s().categoria(),
                    x.s().grupo(), antiga);
        }).toList();
        return new BuscaSoftwaresResponse(carga.fonteDisponivel(), carga.atualizadoEm(), termo, itens);
    }

    public VisaoGeralSoftwaresResponse visaoGeralSoftwares(boolean incluirSistema) {
        Carga carga = carregar();
        // chave do programa -> dados acumulados
        Map<String, Acumulado> programas = new LinkedHashMap<>();
        int computadores = 0;
        for (Avaliado a : carga.itens()) {
            List<Software> softwares = a.equipamento().softwares();
            if (softwares == null) continue;
            computadores++;
            for (Software s : softwares) {
                if (!incluirSistema && mapeador.oculto(s)) continue;
                Acumulado acc = programas.computeIfAbsent(ClassificadorSoftware.chavePrograma(s.nome()), k -> new Acumulado());
                acc.nomes.merge(ClassificadorSoftware.nomePrograma(s.nome()), 1, Integer::sum);
                acc.grupos.merge(s.grupo(), 1, Integer::sum);
                acc.pcs.add(a.equipamento().id());
                if (s.versao() != null) acc.versoes.add(s.versao());
            }
        }
        Map<String, List<VisaoGeralSoftwaresResponse.Programa>> porGrupo = new HashMap<>();
        for (Acumulado acc : programas.values()) {
            List<String> versoes = new ArrayList<>(acc.versoes);
            versoes.sort(ClassificadorSoftware.VERSOES.reversed());
            porGrupo.computeIfAbsent(maisComum(acc.grupos), g -> new ArrayList<>())
                    .add(new VisaoGeralSoftwaresResponse.Programa(maisComum(acc.nomes), acc.pcs.size(), versoes));
        }
        List<VisaoGeralSoftwaresResponse.Grupo> grupos = mapeador.classificador().ordenar(porGrupo.keySet()).stream()
                .map(g -> {
                    List<VisaoGeralSoftwaresResponse.Programa> lista = porGrupo.get(g);
                    lista.sort(Comparator.comparingInt(VisaoGeralSoftwaresResponse.Programa::computadores).reversed()
                            .thenComparing(VisaoGeralSoftwaresResponse.Programa::nome, String.CASE_INSENSITIVE_ORDER));
                    return new VisaoGeralSoftwaresResponse.Grupo(g, lista.size(), List.copyOf(lista));
                })
                .toList();
        return new VisaoGeralSoftwaresResponse(carga.fonteDisponivel(), carga.atualizadoEm(), programas.size(),
                computadores, grupos);
    }

    public ResumoTiResponse resumo() {
        Carga carga = carregar();
        LocalDate hoje = hoje();
        Map<StatusEquipamento, Integer> porStatus = new EnumMap<>(StatusEquipamento.class);
        for (StatusEquipamento s : StatusEquipamento.values()) porStatus.put(s, 0);
        BigDecimal valor = BigDecimal.ZERO;
        int velhos = 0, vencendo = 0, vencida = 0, semPatrimonio = 0, discoCheio = 0, semColeta = 0;
        for (Avaliado a : carga.itens()) {
            EquipamentoGlpi e = a.equipamento();
            porStatus.merge(RegrasAlerta.status(a.alertas()), 1, Integer::sum);
            if (e.aquisicao() != null && e.aquisicao().valor() != null) valor = valor.add(e.aquisicao().valor());
            if (e.maisDe(ANOS_PARA_TROCA, hoje)) velhos++;
            LocalDate garantia = e.garantiaAte();
            if (garantia != null && garantia.isBefore(hoje)) vencida++;
            if (garantia != null && !garantia.isBefore(hoje) && !garantia.isAfter(hoje.plusDays(garantiaDias))) vencendo++;
            if (e.patrimonio() == null || e.patrimonio().isBlank()) semPatrimonio++;
            if (a.alertas().stream().anyMatch(x -> x.tipo() == TipoAlerta.DISCO_CHEIO)) discoCheio++;
            if (a.alertas().stream().anyMatch(x -> x.tipo() == TipoAlerta.SEM_COLETA)) semColeta++;
        }
        Integer perifericos = null;
        BigDecimal valorPerifericos = null;
        boolean fonte = carga.fonteDisponivel();
        List<Bem> outrosBens = List.of();
        try {
            ParqueService.TotalPerifericos t = parque.totalPerifericos();
            perifericos = t.quantidade();
            valorPerifericos = t.valor();
            outrosBens = parque.bensSemComputador();
        } catch (ServicoIndisponivelException ex) {
            fonte = false;
        }
        return new ResumoTiResponse(fonte, carga.atualizadoEm(), carga.itens().size(), porStatus,
                valor, velhos, vencendo, vencida, semPatrimonio, discoCheio, semColeta, perifericos, valorPerifericos,
                porDepartamento(carga, outrosBens));
    }

    /** Computadores (com os alertas da lista) e os outros bens, por departamento; "Sem departamento" por último. */
    private List<ResumoTiResponse.PorDepartamento> porDepartamento(Carga carga, List<Bem> outrosBens) {
        final class Soma {
            int pcs, problemas, atencao;
            BigDecimal valor = BigDecimal.ZERO;

            void somar(StatusEquipamento status, BigDecimal v) {
                if (status == StatusEquipamento.PROBLEMA || status == StatusEquipamento.SEM_COLETA) problemas++;
                if (status == StatusEquipamento.ATENCAO) atencao++;
                if (v != null) valor = valor.add(v);
            }
        }
        Map<Long, Soma> porId = new HashMap<>();
        Soma sem = new Soma();
        int semItens = 0;
        for (Avaliado a : carga.itens()) {
            Soma s = a.departamento() == null ? sem : porId.computeIfAbsent(a.departamento().id(), k -> new Soma());
            if (a.departamento() == null) semItens++;
            s.pcs++;
            s.somar(RegrasAlerta.status(a.alertas()),
                    a.equipamento().aquisicao() != null ? a.equipamento().aquisicao().valor() : null);
        }
        for (Bem b : outrosBens) {
            Soma s = b.departamento() == null ? sem : porId.computeIfAbsent(b.departamento().id(), k -> new Soma());
            if (b.departamento() == null) semItens++;
            s.somar(RegrasAlerta.status(alertasSemComputador(b)), b.aquisicao() != null ? b.aquisicao().valor() : null);
        }
        List<ResumoTiResponse.PorDepartamento> lista = new ArrayList<>();
        for (Departamento d : departamentos.findAll(org.springframework.data.domain.Sort.by("nome", "id"))) {
            Soma s = porId.getOrDefault(d.getId(), new Soma());
            lista.add(new ResumoTiResponse.PorDepartamento(d.getId(), d.getNome(), d.getCor(), s.pcs, s.valor, s.problemas,
                    s.atencao));
        }
        if (semItens > 0) {
            lista.add(new ResumoTiResponse.PorDepartamento(null, DepartamentoResumo.SEM_DEPARTAMENTO, null, sem.pcs, sem.valor,
                    sem.problemas, sem.atencao));
        }
        return lista;
    }

    // ---- Carga ----

    private Carga carregar() {
        glpi.exigirConfiguracao();
        DadoGlpi<JsonNode> lista = glpi.computadores();
        List<JsonNode> computadores = MapeadorGlpi.itens(lista.dados()).stream()
                .filter(c -> c.path("is_template").asInt(0) != 1 && c.path("is_deleted").asInt(0) != 1)
                .toList();
        Map<Integer, DadoGlpi<JsonNode>> inventarios =
                glpi.inventarios(computadores.stream().map(c -> c.path("id").asInt(0)).toList());

        boolean fonteDisponivel = lista.fonteDisponivel();
        Instant atualizadoEm = lista.atualizadoEm();
        Map<Integer, List<JsonNode>> sistemas;
        try {
            DadoGlpi<JsonNode> lote = glpi.sistemasOperacionais();
            sistemas = MapeadorGlpi.sistemasPorComputador(lote.dados());
            fonteDisponivel &= lote.fonteDisponivel();
            atualizadoEm = maisAntigo(atualizadoEm, lote.atualizadoEm());
        } catch (ServicoIndisponivelException e) {
            sistemas = Map.of(); // a lista sai sem o SO, marcada como fonte indisponível
            fonteDisponivel = false;
        }
        Firmwares firmwares = firmwares();
        fonteDisponivel &= firmwares.fonteDisponivel();

        Retrato retrato = vinculos.carregar();
        LocalDateTime agora = LocalDateTime.now(clock);
        List<Avaliado> itens = new ArrayList<>();
        for (JsonNode c : computadores) {
            int id = c.path("id").asInt(0);
            DadoGlpi<JsonNode> inv = inventarios.get(id);
            JsonNode inventario = inv != null ? inv.dados() : null;
            if (inventario == null && inv != null && inv.fonteDisponivel()) {
                continue; // excluído no GLPI depois que a lista foi lida
            }
            if (inventario == null) {
                fonteDisponivel = false;
            } else {
                fonteDisponivel &= inv.fonteDisponivel();
                atualizadoEm = maisAntigo(atualizadoEm, inv.atualizadoEm());
            }
            EquipamentoGlpi e = mapeador.mapearNaLista(c, inventario, sistemas.getOrDefault(id, List.of()), firmwares.porId());
            itens.add(avaliar(e, retrato, agora));
        }
        itens.sort(Comparator.comparing((Avaliado a) -> a.equipamento().nome(), POR_NOME));
        return new Carga(fonteDisponivel, atualizadoEm, itens);
    }

    /** Sem os firmwares a ficha só perde versão e data da BIOS (e a idade por ela). */
    private Firmwares firmwares() {
        try {
            DadoGlpi<JsonNode> lote = glpi.firmwares();
            return new Firmwares(MapeadorGlpi.firmwaresPorId(lote.dados()), lote.fonteDisponivel());
        } catch (ServicoIndisponivelException e) {
            return new Firmwares(Map.of(), false);
        }
    }

    private Avaliado avaliar(EquipamentoGlpi e, Retrato retrato, LocalDateTime agora) {
        Dono dono = retrato.dono(TipoItem.COMPUTADOR.itemtype(), e.id());
        return new Avaliado(e, regras.avaliar(RegrasAlerta.Dados.de(e), agora), dono,
                retrato.departamento(TipoItem.COMPUTADOR.itemtype(), e.id(), dono));
    }

    /** O GLPI expande states_id para o nome; o id para o formulário sai da lista de estados. */
    private Integer estadoId(String estado) {
        if (estado == null) {
            return null;
        }
        try {
            for (JsonNode s : MapeadorGlpi.itens(glpi.estados().dados())) {
                if (estado.equals(MapeadorGlpi.texto(s, "completename")) || estado.equals(MapeadorGlpi.texto(s, "name"))) {
                    return s.path("id").asInt();
                }
            }
        } catch (RuntimeException e) {
            // sem a lista de estados, a ficha sai sem o id
        }
        return null;
    }

    // ---- Ficha: grupos e histórico ----

    private Map<String, Integer> contagemPorGrupo(List<Software> softwares) {
        Map<String, Integer> contagem = new LinkedHashMap<>();
        for (String grupo : mapeador.classificador().nomesDosGrupos()) {
            if (!ClassificadorSoftware.importa(grupo)) continue;
            long n = softwares.stream().filter(s -> grupo.equals(s.grupo())).count();
            if (n > 0) contagem.put(grupo, (int) n);
        }
        return contagem;
    }

    private List<EventoHistorico> historico(EquipamentoGlpi e, Dono responsavel) {
        List<EventoHistorico> doPortal = alteracoes.findByGlpiIdOrderByEmDescIdDesc(e.id()).stream()
                .map(this::evento)
                .toList();
        List<EventoHistorico> eventos = new ArrayList<>(doPortal);
        for (EventoHistorico g : e.eventos()) {
            boolean repetido = g.tipo() == TipoEvento.PATRIMONIO && doPortal.stream().anyMatch(p ->
                    Duration.between(p.em(), g.em()).abs().compareTo(MESMA_GRAVACAO) <= 0);
            if (!repetido) eventos.add(g);
        }
        Aquisicao aq = e.aquisicao();
        if (aq != null && aq.dataCompra() != null) {
            StringBuilder d = new StringBuilder("Comprado");
            if (aq.fornecedor() != null) d.append(" · ").append(aq.fornecedor());
            if (aq.garantiaVitalicia()) d.append(" · garantia vitalícia");
            else if (aq.garantiaMeses() != null) d.append(" · garantia de ").append(aq.garantiaMeses()).append(" meses");
            eventos.add(new EventoHistorico(aq.dataCompra().atStartOfDay(), TipoEvento.PATRIMONIO, d.toString(),
                    OrigemEvento.GLPI, null));
        }
        if (responsavel != null && responsavel.responsavel().getDesde() != null) {
            eventos.add(new EventoHistorico(responsavel.responsavel().getDesde().atStartOfDay(), TipoEvento.USUARIO,
                    "Entregue a " + responsavel.nome(), OrigemEvento.PORTAL, responsavel.responsavel().getAlteradoPor()));
        }
        return eventos.stream()
                .sorted(Comparator.comparing(EventoHistorico::em).reversed())
                .limit(EVENTOS_NA_FICHA)
                .toList();
    }

    private EventoHistorico evento(Alteracao a) {
        String rotulo = PatrimonioService.rotulo(a.getCampo());
        String descricao = rotulo + ": " + (a.getDe() == null ? "—" : a.getDe()) + " → " + (a.getPara() == null ? "—" : a.getPara());
        return new EventoHistorico(LocalDateTime.ofInstant(a.getEm(), clock.getZone()), PatrimonioService.tipoEvento(a.getCampo()),
                descricao, OrigemEvento.PORTAL, a.getUsuario());
    }

    // ---- Apoio ----

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }

    private static String nomeResponsavel(Avaliado a) {
        return a.responsavel() != null ? a.responsavel().nome() : null;
    }

    private static Instant maisAntigo(Instant a, Instant b) {
        return b != null && b.isBefore(a) ? b : a;
    }

    /** O valor mais frequente; empate, o primeiro em ordem alfabética. */
    private static String maisComum(Map<String, Integer> contagem) {
        return contagem.entrySet().stream()
                .max(Comparator.comparingInt((Map.Entry<String, Integer> x) -> x.getValue())
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static final class Acumulado {
        final Map<String, Integer> nomes = new HashMap<>();
        final Map<String, Integer> grupos = new HashMap<>();
        final Set<Integer> pcs = new LinkedHashSet<>();
        final Set<String> versoes = new TreeSet<>(ClassificadorSoftware.VERSOES.thenComparing(Comparator.naturalOrder()));
    }

    private record Firmwares(Map<Integer, JsonNode> porId, boolean fonteDisponivel) {}

    private record Carga(boolean fonteDisponivel, Instant atualizadoEm, List<Avaliado> itens) {}

    private record Avaliado(EquipamentoGlpi equipamento, List<AlertaTi> alertas, Dono responsavel,
                            DepartamentoResumo departamento) {

        EquipamentoResumoResponse resumo(LocalDate hoje) {
            EquipamentoGlpi e = equipamento;
            ResponsavelDto r = responsavel != null ? responsavel.dto() : null;
            return new EquipamentoResumoResponse(e.id(), e.nome(), e.tipo(), e.tipoOriginal(), e.fabricante(), e.modelo(), e.serie(),
                    e.patrimonio(), e.estado(), r, e.usuarioLogado(), e.usuario(), e.usuarioOrigem(), e.local(), departamento,
                    departamento,
                    e.ultimaColeta(), e.ultimoBoot(), e.sistema(), e.discoUsoPct(), e.garantiaAte(), e.idadeAnos(hoje),
                    e.idadeOrigem(), RegrasAlerta.status(alertas), alertas);
        }
    }
}
