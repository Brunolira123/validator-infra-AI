package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.BuscaSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EquipamentoResumoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaEquipamentosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Monta lista, ficha, alertas e busca de softwares a partir do GLPI.
 * <p>
 * Lista (sem cache): GET /Computer, GET /Item_OperatingSystem (SO de todos numa chamada) e GET /Computer/{id} de cada
 * computador, este ainda necessário porque disco, garantia e softwares, de que os alertas dependem, só vêm nele.
 * Antivírus só na ficha. Cada resposta tem cache de 5 min.
 */
@Service
public class TiService {

    static final int BUSCA_MINIMA = 2;

    private static final Comparator<String> POR_NOME =
            Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER);

    private final GlpiClient glpi;
    private final MapeadorGlpi mapeador;
    private final RegrasAlerta regras;
    private final Clock clock;

    public TiService(GlpiClient glpi, MapeadorGlpi mapeador, RegrasAlerta regras,
                     @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso) {
        this.glpi = glpi;
        this.mapeador = mapeador;
        this.regras = regras;
        this.clock = Clock.system(ZoneId.of(fuso));
    }

    public ListaEquipamentosResponse listar() {
        Carga carga = carregar();
        return new ListaEquipamentosResponse(carga.fonteDisponivel(), carga.atualizadoEm(),
                carga.itens().stream().map(Avaliado::resumo).toList());
    }

    public FichaEquipamentoResponse ficha(int id, boolean incluirSistema) {
        glpi.exigirConfiguracao();
        DadoGlpi<FichaGlpi> dado = glpi.ficha(id);
        EquipamentoGlpi e = mapeador.mapear(dado.dados().computador(), dado.dados());
        Avaliado avaliado = avaliar(e, LocalDateTime.now(clock));
        List<Software> todos = e.softwares();
        List<Software> visiveis = incluirSistema ? todos : todos.stream().filter(s -> !mapeador.oculto(s)).toList();
        return new FichaEquipamentoResponse(dado.fonteDisponivel(), dado.atualizadoEm(), avaliado.resumo(),
                e.hardware(), e.discos(), e.sistemaOperacional(), e.antivirus(), e.rede(), e.aquisicao(),
                visiveis, todos.size() - visiveis.size());
    }

    public AlertasResponse alertas() {
        Carga carga = carregar();
        Map<TipoAlerta, List<AlertasResponse.Ocorrencia>> porTipo = new EnumMap<>(TipoAlerta.class);
        for (Avaliado a : carga.itens()) {
            for (AlertaTi alerta : a.alertas()) {
                porTipo.computeIfAbsent(alerta.tipo(), t -> new ArrayList<>()).add(new AlertasResponse.Ocorrencia(
                        a.equipamento().id(), a.equipamento().nome(), a.equipamento().usuario(), alerta.nivel(), alerta.mensagem()));
            }
        }
        List<AlertasResponse.Grupo> grupos = porTipo.entrySet().stream()
                .map(g -> new AlertasResponse.Grupo(g.getKey(),
                        g.getValue().stream().map(AlertasResponse.Ocorrencia::nivel).max(Comparator.naturalOrder()).orElseThrow(),
                        g.getValue().size(),
                        List.copyOf(g.getValue())))
                .sorted(Comparator.comparing(AlertasResponse.Grupo::nivel).reversed()
                        .thenComparing(AlertasResponse.Grupo::tipo))
                .toList();
        return new AlertasResponse(carga.fonteDisponivel(), carga.atualizadoEm(), grupos);
    }

    public BuscaSoftwaresResponse buscarSoftwares(String busca, boolean incluirSistema) {
        String termo = busca == null ? "" : busca.trim();
        if (termo.length() < BUSCA_MINIMA) {
            throw new IllegalArgumentException("Informe ao menos " + BUSCA_MINIMA + " caracteres na busca");
        }
        String termoMinusculo = termo.toLowerCase(Locale.ROOT);
        Carga carga = carregar();
        List<BuscaSoftwaresResponse.Ocorrencia> itens = new ArrayList<>();
        for (Avaliado a : carga.itens()) {
            EquipamentoGlpi e = a.equipamento();
            if (e.softwares() == null) continue;
            for (Software s : e.softwares()) {
                if (!incluirSistema && mapeador.oculto(s)) continue;
                if (s.nome().toLowerCase(Locale.ROOT).contains(termoMinusculo)) {
                    itens.add(new BuscaSoftwaresResponse.Ocorrencia(e.id(), e.nome(), e.usuario(), s.nome(), s.versao(), s.categoria()));
                }
            }
        }
        return new BuscaSoftwaresResponse(carga.fonteDisponivel(), carga.atualizadoEm(), termo, itens);
    }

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
            itens.add(avaliar(mapeador.mapearNaLista(c, inventario, sistemas.getOrDefault(id, List.of())), agora));
        }
        itens.sort(Comparator.comparing((Avaliado a) -> a.equipamento().nome(), POR_NOME));
        return new Carga(fonteDisponivel, atualizadoEm, itens);
    }

    private static Instant maisAntigo(Instant a, Instant b) {
        return b != null && b.isBefore(a) ? b : a;
    }

    private Avaliado avaliar(EquipamentoGlpi e, LocalDateTime agora) {
        return new Avaliado(e, regras.avaliar(RegrasAlerta.Dados.de(e), agora));
    }

    private record Carga(boolean fonteDisponivel, Instant atualizadoEm, List<Avaliado> itens) {}

    private record Avaliado(EquipamentoGlpi equipamento, List<AlertaTi> alertas) {

        EquipamentoResumoResponse resumo() {
            EquipamentoGlpi e = equipamento;
            return new EquipamentoResumoResponse(e.id(), e.nome(), e.tipo(), e.fabricante(), e.modelo(), e.serie(),
                    e.patrimonio(), e.usuario(), e.usuarioOrigem(), e.local(), e.ultimaColeta(), e.ultimoBoot(),
                    e.sistema(), e.discoUsoPct(), e.garantiaAte(), RegrasAlerta.status(alertas), alertas);
        }
    }
}
