package br.com.vrinteriorpaulista.validator_infra.monitor.service;

import br.com.vrinteriorpaulista.validator_infra.monitor.dto.HistoricoVerificacoesResponse;
import br.com.vrinteriorpaulista.validator_infra.monitor.dto.HistoricoVerificacoesResponse.Dia;
import br.com.vrinteriorpaulista.validator_infra.monitor.dto.HistoricoVerificacoesResponse.Status;
import br.com.vrinteriorpaulista.validator_infra.monitor.dto.HistoricoVerificacoesResponse.Verificacao;
import br.com.vrinteriorpaulista.validator_infra.monitor.entity.ClienteMonitorado;
import br.com.vrinteriorpaulista.validator_infra.monitor.repository.ClienteMonitoradoRepository;
import br.com.vrinteriorpaulista.validator_infra.monitor.repository.ExecucaoRepository;
import br.com.vrinteriorpaulista.validator_infra.monitor.repository.ExecucaoRepository.ExecucaoDoDia;
import br.com.vrinteriorpaulista.validator_infra.monitor.repository.ExecucaoRepository.TipoDoDia;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Histórico de verificações dos clientes ativos por dia (GET /api/monitor/historico-verificacoes). Quatro
 * consultas fixas (clientes ativos, última execução de cada cliente por dia, lojas/falhas por tipo nessa
 * execução e os tipos da janela), sem N+1. Os dias são contados no fuso app.monitor.fuso.
 * <p>
 * Os tipos são os que aparecem em qualquer execução da janela, de qualquer cliente ativo: todo cliente recebe
 * todos eles, com NAO_SE_APLICA nos dias em que rodou sem trazer o tipo.
 */
@Service
public class HistoricoVerificacoesService {

    public static final int DIAS_PADRAO = 7;
    public static final int MAX_DIAS = 31;

    private final ClienteMonitoradoRepository clienteRepo;
    private final ExecucaoRepository execucaoRepo;
    private final ZoneId fuso;

    public HistoricoVerificacoesService(ClienteMonitoradoRepository clienteRepo, ExecucaoRepository execucaoRepo,
                                        @Value("${app.monitor.fuso:America/Sao_Paulo}") ZoneId fuso) {
        this.clienteRepo = clienteRepo;
        this.execucaoRepo = execucaoRepo;
        this.fuso = fuso;
    }

    @Transactional(readOnly = true)
    public List<HistoricoVerificacoesResponse> historico(int dias) {
        if (dias < 1 || dias > MAX_DIAS) {
            throw new IllegalArgumentException("dias deve estar entre 1 e " + MAX_DIAS);
        }
        LocalDate hoje = LocalDate.now(fuso);
        LocalDate inicio = hoje.minusDays(dias - 1L);
        Instant desde = inicio.atStartOfDay(fuso).toInstant();

        List<ClienteMonitorado> clientes = clienteRepo.findByAtivoTrueOrderByNomeAsc();
        Map<Long, Map<LocalDate, Boolean>> comErro = new HashMap<>();
        for (ExecucaoDoDia e : execucaoRepo.findUltimaExecucaoPorDia(desde, fuso.getId())) {
            comErro.computeIfAbsent(e.getClienteId(), id -> new HashMap<>()).put(e.getDia(), e.getComErro());
        }
        Map<Long, Map<LocalDate, Map<String, TipoDoDia>>> tiposPorDia = new HashMap<>();
        for (TipoDoDia t : execucaoRepo.findTiposDaUltimaExecucaoPorDia(desde, fuso.getId())) {
            tiposPorDia.computeIfAbsent(t.getClienteId(), id -> new HashMap<>())
                    .computeIfAbsent(t.getDia(), d -> new HashMap<>())
                    .put(t.getTipo(), t);
        }
        List<String> tipos = List.copyOf(new TreeSet<>(execucaoRepo.findTiposDesde(desde)));

        List<LocalDate> datas = inicio.datesUntil(hoje.plusDays(1)).toList();
        return clientes.stream()
                .map(c -> cliente(c.getId(), datas, tipos,
                        comErro.getOrDefault(c.getId(), Map.of()),
                        tiposPorDia.getOrDefault(c.getId(), Map.of())))
                .toList();
    }

    private static HistoricoVerificacoesResponse cliente(Long clienteId, List<LocalDate> datas, List<String> tipos,
                                                         Map<LocalDate, Boolean> comErro,
                                                         Map<LocalDate, Map<String, TipoDoDia>> tiposPorDia) {
        List<Dia> dias = new ArrayList<>(datas.size());
        for (LocalDate data : datas) {
            Boolean erro = comErro.get(data);
            Map<String, TipoDoDia> doDia = tiposPorDia.getOrDefault(data, Map.of());
            List<Verificacao> verificacoes = tipos.stream()
                    .map(tipo -> verificacao(tipo, erro, doDia.get(tipo)))
                    .toList();
            dias.add(new Dia(data, verificacoes));
        }
        return new HistoricoVerificacoesResponse(clienteId, dias, falhasSeguidas(tipos, dias));
    }

    private static Verificacao verificacao(String tipo, Boolean erro, TipoDoDia agregado) {
        if (erro == null) return new Verificacao(tipo, Status.NAO_RODOU, 0, 0);
        if (erro) return new Verificacao(tipo, Status.ERRO, 0, 0);
        if (agregado == null) return new Verificacao(tipo, Status.NAO_SE_APLICA, 0, 0);
        long falhas = agregado.getFalhas();
        return new Verificacao(tipo, falhas > 0 ? Status.FALHA : Status.OK, agregado.getLojas(), falhas);
    }

    /** De hoje para trás: FALHA e ERRO contam, NAO_RODOU e NAO_SE_APLICA são pulados, OK para a contagem. */
    private static Map<String, Integer> falhasSeguidas(List<String> tipos, List<Dia> dias) {
        Map<String, Integer> resultado = new LinkedHashMap<>();
        for (int i = 0; i < tipos.size(); i++) {
            int seguidas = 0;
            for (int d = dias.size() - 1; d >= 0; d--) {
                Status s = dias.get(d).verificacoes().get(i).status();
                if (s == Status.OK) break;
                if (s == Status.FALHA || s == Status.ERRO) seguidas++;
            }
            resultado.put(tipos.get(i), seguidas);
        }
        return resultado;
    }
}
