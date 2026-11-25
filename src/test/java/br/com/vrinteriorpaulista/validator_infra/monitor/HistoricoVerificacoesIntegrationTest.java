package br.com.vrinteriorpaulista.validator_infra.monitor;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.enums.Perfil;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DiscordNotifier;
import br.com.vrinteriorpaulista.validator_infra.repository.UsuarioRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/monitor/historico-verificacoes. O banco é compartilhado entre os testes: cada teste cria os próprios
 * clientes e lê só eles na resposta. As execuções são enviadas pelo endpoint do agente e depois "voltam" N dias
 * no recebido_em.
 */
@IntegrationTest
class HistoricoVerificacoesIntegrationTest {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UsuarioRepository usuarioRepo;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManagerFactory emf;

    @MockitoBean
    private DiscordNotifier discord;

    private String admin;
    private String prefixo;

    @BeforeEach
    void setUp() throws Exception {
        admin = token("admin", "admin");
        prefixo = "Historico " + UUID.randomUUID().toString().substring(0, 8);
    }

    // ---- Os 5 status ----

    @Test
    void cincoStatusPelaUltimaExecucaoDoDia() throws Exception {
        Cliente c = cadastrar(prefixo + " Status");
        enviar(c, ERRO, 3);
        enviar(c, falhaConsistencia(), 2);
        enviar(c, SO_ENCERRAMENTO, 1);
        // Hoje: a primeira falha, a última passa. Vale a última
        enviar(c, falhaConsistencia(), 0);
        enviar(c, TUDO_OK, 0);

        Map<String, Object> h = historico(c, 5);
        List<String> datas = JsonPath.read(h, "$.dias[*].data");
        LocalDate hoje = LocalDate.now(FUSO);
        assertThat(datas).containsExactly(hoje.minusDays(4).toString(), hoje.minusDays(3).toString(),
                hoje.minusDays(2).toString(), hoje.minusDays(1).toString(), hoje.toString());

        assertThat(statusDe(h, 0, "CONSISTENCIA")).isEqualTo("NAO_RODOU");
        assertThat(statusDe(h, 1, "CONSISTENCIA")).isEqualTo("ERRO");
        assertThat(statusDe(h, 1, "ENCERRAMENTO")).isEqualTo("ERRO");
        assertThat(statusDe(h, 2, "CONSISTENCIA")).isEqualTo("FALHA");
        assertThat(verificacao(h, 2, "CONSISTENCIA")).containsEntry("lojas", 2).containsEntry("falhas", 1);
        assertThat(statusDe(h, 2, "ENCERRAMENTO")).isEqualTo("OK");
        assertThat(statusDe(h, 3, "CONSISTENCIA")).isEqualTo("NAO_SE_APLICA");
        assertThat(verificacao(h, 3, "CONSISTENCIA")).containsEntry("lojas", 0).containsEntry("falhas", 0);
        assertThat(statusDe(h, 3, "ENCERRAMENTO")).isEqualTo("OK");
        assertThat(statusDe(h, 4, "CONSISTENCIA")).isEqualTo("OK");
        assertThat(verificacao(h, 4, "CONSISTENCIA")).containsEntry("lojas", 2).containsEntry("falhas", 0);
    }

    @Test
    void tipoQueNuncaApareceNoClienteVemComoNaoSeAplicaESoAtivosEntram() throws Exception {
        Cliente semConsistencia = cadastrar(prefixo + " Sem consistencia");
        enviar(semConsistencia, SO_ENCERRAMENTO, 1);
        enviar(semConsistencia, SO_ENCERRAMENTO, 0);
        // Outro cliente traz a CONSISTENCIA para a janela
        Cliente comConsistencia = cadastrar(prefixo + " Com consistencia");
        enviar(comConsistencia, TUDO_OK, 0);
        Cliente inativo = cadastrar(prefixo + " Inativo");
        enviar(inativo, TUDO_OK, 0);
        mockMvc.perform(post("/api/monitor/clientes/{id}/desativar", inativo.id()).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());

        Map<String, Object> h = historico(semConsistencia, 3);
        assertThat(statusDe(h, 0, "CONSISTENCIA")).isEqualTo("NAO_RODOU");
        assertThat(statusDe(h, 1, "CONSISTENCIA")).isEqualTo("NAO_SE_APLICA");
        assertThat(statusDe(h, 2, "CONSISTENCIA")).isEqualTo("NAO_SE_APLICA");
        assertThat(statusDe(h, 2, "ENCERRAMENTO")).isEqualTo("OK");
        assertThat(falhasSeguidas(h)).containsEntry("CONSISTENCIA", 0).containsEntry("ENCERRAMENTO", 0);

        List<Integer> ids = JsonPath.read(lista(3), "$[*].clienteId");
        assertThat(ids).contains(semConsistencia.id().intValue(), comConsistencia.id().intValue())
                .doesNotContain(inativo.id().intValue());
    }

    // ---- falhasSeguidas ----

    @Test
    void sequenciaDeFalhasContaErroTambem() throws Exception {
        Cliente c = cadastrar(prefixo + " Sequencia");
        enviar(c, TUDO_OK, 3);
        enviar(c, falhaConsistencia(), 2);
        enviar(c, ERRO, 1);
        enviar(c, falhaConsistencia(), 0);

        // CONSISTENCIA: falha, erro, falha = 3. ENCERRAMENTO: hoje passou, o ERRO de ontem não conta mais
        Map<String, Object> h = historico(c, 7);
        assertThat(falhasSeguidas(h)).containsEntry("CONSISTENCIA", 3).containsEntry("ENCERRAMENTO", 0);
    }

    @Test
    void diaSemExecucaoNoMeioNaoZera() throws Exception {
        Cliente c = cadastrar(prefixo + " Buraco");
        enviar(c, TUDO_OK, 4);
        enviar(c, falhaConsistencia(), 3);
        // 2 dias atrás: nada
        enviar(c, falhaConsistencia(), 1);
        enviar(c, falhaConsistencia(), 0);

        Map<String, Object> h = historico(c, 7);
        assertThat(statusDe(h, 4, "CONSISTENCIA")).isEqualTo("NAO_RODOU");
        assertThat(falhasSeguidas(h)).containsEntry("CONSISTENCIA", 3);
    }

    @Test
    void okZeraASequencia() throws Exception {
        Cliente c = cadastrar(prefixo + " Zera");
        enviar(c, falhaConsistencia(), 3);
        enviar(c, falhaConsistencia(), 2);
        enviar(c, TUDO_OK, 1);
        enviar(c, falhaConsistencia(), 0);
        assertThat(falhasSeguidas(historico(c, 7))).containsEntry("CONSISTENCIA", 1);

        Cliente okHoje = cadastrar(prefixo + " Ok hoje");
        enviar(okHoje, falhaConsistencia(), 1);
        enviar(okHoje, TUDO_OK, 0);
        assertThat(falhasSeguidas(historico(okHoje, 7))).containsEntry("CONSISTENCIA", 0);
    }

    @Test
    void naoSeAplicaNoMeioNaoZera() throws Exception {
        Cliente c = cadastrar(prefixo + " Nao se aplica");
        enviar(c, TUDO_OK, 3);
        enviar(c, falhaConsistencia(), 2);
        enviar(c, SO_ENCERRAMENTO, 1);
        enviar(c, falhaConsistencia(), 0);

        Map<String, Object> h = historico(c, 7);
        assertThat(statusDe(h, 5, "CONSISTENCIA")).isEqualTo("NAO_SE_APLICA");
        assertThat(falhasSeguidas(h)).containsEntry("CONSISTENCIA", 2).containsEntry("ENCERRAMENTO", 0);
    }

    // ---- Virada de dia ----

    @Test
    void viradaDeDiaContaNoFusoDeSaoPaulo() throws Exception {
        LocalDate hoje = LocalDate.now(FUSO);
        // 22:30 de ontem em SP = 01:30 UTC de hoje; 00:30 de hoje em SP = 03:30 UTC de hoje.
        // Agrupando por UTC, as duas cairiam em hoje e ontem ficaria NAO_RODOU
        Instant ontemAs2230 = hoje.minusDays(1).atTime(22, 30).atZone(FUSO).toInstant();
        Instant hojeAs0030 = hoje.atTime(0, 30).atZone(FUSO).toInstant();
        assertThat(ontemAs2230.atZone(ZoneOffset.UTC).toLocalDate()).isEqualTo(hoje);
        assertThat(ontemAs2230.atZone(ZoneOffset.UTC).getHour()).isEqualTo(1);
        assertThat(hojeAs0030.atZone(ZoneOffset.UTC).getHour()).isEqualTo(3);

        Cliente c = cadastrar(prefixo + " Virada");
        enviarEm(c, falhaConsistencia(), ontemAs2230);
        enviarEm(c, TUDO_OK, hojeAs0030);

        Map<String, Object> h = historico(c, 2);
        assertThat((List<String>) JsonPath.read(h, "$.dias[*].data"))
                .containsExactly(hoje.minusDays(1).toString(), hoje.toString());
        assertThat(statusDe(h, 0, "CONSISTENCIA")).isEqualTo("FALHA");
        assertThat(statusDe(h, 1, "CONSISTENCIA")).isEqualTo("OK");
        assertThat(falhasSeguidas(h)).containsEntry("CONSISTENCIA", 0);
    }

    // ---- Parâmetro dias, perfis e consultas ----

    @Test
    void limiteDeDias() throws Exception {
        Cliente c = cadastrar(prefixo + " Dias");
        enviar(c, TUDO_OK, 0);
        // Fora da janela de 7 dias: não entra
        enviar(c, falhaConsistencia(), 7);

        Map<String, Object> padrao = doCliente(c, JsonPath.read(
                mockMvc.perform(get("/api/monitor/historico-verificacoes").header(HttpHeaders.AUTHORIZATION, admin))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$"));
        assertThat((List<?>) JsonPath.read(padrao, "$.dias")).hasSize(7);
        assertThat(falhasSeguidas(padrao)).containsEntry("CONSISTENCIA", 0);

        assertThat((List<?>) JsonPath.read(historico(c, 1), "$.dias")).hasSize(1);
        assertThat((List<?>) JsonPath.read(historico(c, 31), "$.dias")).hasSize(31);
        assertThat(statusDe(historico(c, 8), 0, "CONSISTENCIA")).isEqualTo("FALHA");

        for (String invalido : List.of("0", "32", "-1")) {
            mockMvc.perform(get("/api/monitor/historico-verificacoes").param("dias", invalido)
                            .header(HttpHeaders.AUTHORIZATION, admin))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void mesmosPerfisDaListaDeClientes() throws Exception {
        String suporte = token(usuario(Perfil.SUPORTE), "senha123");
        String diretoria = token(usuario(Perfil.DIRETORIA), "senha123");
        String comercial = token(usuario(Perfil.COMERCIAL), "senha123");

        for (String t : List.of(suporte, diretoria)) {
            mockMvc.perform(get("/api/monitor/historico-verificacoes").header(HttpHeaders.AUTHORIZATION, t))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/monitor/historico-verificacoes").header(HttpHeaders.AUTHORIZATION, comercial))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/monitor/clientes").header(HttpHeaders.AUTHORIZATION, comercial))
                .andExpect(status().isForbidden());
    }

    @Test
    void numeroFixoDeConsultas() throws Exception {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        boolean antes = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        try {
            Cliente um = cadastrar(prefixo + " Q1");
            enviar(um, falhaConsistencia(), 1);
            enviar(um, TUDO_OK, 0);
            long comUm = consultas(stats);

            for (int i = 2; i <= 6; i++) {
                Cliente c = cadastrar(prefixo + " Q" + i);
                enviar(c, ERRO, 2);
                enviar(c, falhaConsistencia(), 1);
                enviar(c, SO_ENCERRAMENTO, 0);
            }
            long comSeis = consultas(stats);

            // Clientes ativos, última execução por dia, lojas/falhas por tipo e tipos da janela
            assertThat(comUm).isEqualTo(4);
            assertThat(comSeis).isEqualTo(comUm);
        } finally {
            stats.setStatisticsEnabled(antes);
        }
    }

    private long consultas(Statistics stats) throws Exception {
        String t = token("admin", "admin");
        stats.clear();
        mockMvc.perform(get("/api/monitor/historico-verificacoes").header(HttpHeaders.AUTHORIZATION, t))
                .andExpect(status().isOk());
        return stats.getPrepareStatementCount();
    }

    // ---- Helpers ----

    private static final String TUDO_OK = resultado(true, true);
    private static final String ERRO = """
            {"origem":"AGENDADO","executadoEm":"2026-11-25T07:00:00-03:00","versaoAgente":"2.4.3",
             "erro":"Connection refused","lojas":[]}
            """;
    /** Agente 2.4.3+ com nenhuma loja que usa consistência. */
    private static final String SO_ENCERRAMENTO = """
            {"origem":"AGENDADO","executadoEm":"2026-11-25T07:00:00-03:00","versaoAgente":"2.4.3",
             "lojas":[
               {"lojaId":1,"descricao":"LOJA 1","verificacoes":[{"tipo":"ENCERRAMENTO","ok":true}]},
               {"lojaId":2,"descricao":"LOJA 2","verificacoes":[{"tipo":"ENCERRAMENTO","ok":true}]}
             ]}
            """;

    /** Duas lojas; a consistência da loja 2 falha. */
    private static String falhaConsistencia() {
        return resultado(false, true);
    }

    private static String resultado(boolean consistenciaLoja2, boolean encerramento) {
        return """
                {"origem":"AGENDADO","executadoEm":"2026-11-25T07:00:00-03:00","versaoAgente":"2.4.3",
                 "lojas":[
                   {"lojaId":1,"descricao":"LOJA 1","verificacoes":[
                     {"tipo":"CONSISTENCIA","ok":true},{"tipo":"ENCERRAMENTO","ok":%2$s}]},
                   {"lojaId":2,"descricao":"LOJA 2","verificacoes":[
                     {"tipo":"CONSISTENCIA","ok":%1$s},{"tipo":"ENCERRAMENTO","ok":%2$s}]}
                 ]}
                """.formatted(consistenciaLoja2, encerramento);
    }

    private record Cliente(Long id, String agente) {}

    private Cliente cadastrar(String nome) throws Exception {
        String resposta = mockMvc.perform(post("/api/monitor/clientes")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"" + nome + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return new Cliente(((Number) JsonPath.read(resposta, "$.cliente.id")).longValue(),
                "Agente " + JsonPath.read(resposta, "$.token"));
    }

    /** Envia o resultado como o agente e leva a execução recebida para diasAtras dias atrás. */
    private void enviar(Cliente c, String corpo, int diasAtras) throws Exception {
        mockMvc.perform(post("/api/monitor/agente/resultados")
                        .header(HttpHeaders.AUTHORIZATION, c.agente())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo))
                .andExpect(status().isNoContent());
        if (diasAtras > 0) {
            jdbc.update("""
                    update monitor.execucao set recebido_em = recebido_em - make_interval(days => ?)
                    where id = (select max(id) from monitor.execucao where cliente_id = ?)
                    """, diasAtras, c.id());
        }
    }

    /** Envia o resultado como o agente e grava o recebido_em exato da execução direto no banco. */
    private void enviarEm(Cliente c, String corpo, Instant recebidoEm) throws Exception {
        enviar(c, corpo, 0);
        jdbc.update("""
                update monitor.execucao set recebido_em = ?
                where id = (select max(id) from monitor.execucao where cliente_id = ?)
                """, recebidoEm.atOffset(ZoneOffset.UTC), c.id());
    }

    private String lista(int dias) throws Exception {
        return mockMvc.perform(get("/api/monitor/historico-verificacoes").param("dias", String.valueOf(dias))
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private Map<String, Object> historico(Cliente c, int dias) throws Exception {
        return doCliente(c, JsonPath.read(lista(dias), "$"));
    }

    private static Map<String, Object> doCliente(Cliente c, List<Map<String, Object>> todos) {
        return todos.stream()
                .filter(h -> ((Number) h.get("clienteId")).longValue() == c.id())
                .findFirst()
                .orElseThrow(() -> new AssertionError("cliente " + c.id() + " fora do histórico"));
    }

    private static Map<String, Object> verificacao(Map<String, Object> h, int dia, String tipo) {
        List<Map<String, Object>> v = JsonPath.read(h, "$.dias[" + dia + "].verificacoes[?(@.tipo == '" + tipo + "')]");
        assertThat(v).hasSize(1);
        return v.get(0);
    }

    private static String statusDe(Map<String, Object> h, int dia, String tipo) {
        return (String) verificacao(h, dia, tipo).get("status");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> falhasSeguidas(Map<String, Object> h) {
        return (Map<String, Object>) h.get("falhasSeguidas");
    }

    private String token(String login, String senha) throws Exception {
        String resposta = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"" + login + "\",\"senha\":\"" + senha + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(resposta, "$.token");
    }

    private String usuario(Perfil perfil) {
        String login = "historico." + perfil.name().toLowerCase();
        if (usuarioRepo.findByLogin(login).isEmpty()) {
            Usuario u = new Usuario();
            u.setLogin(login);
            u.setSenha(passwordEncoder.encode("senha123"));
            u.setNome("Usuário " + perfil);
            u.setEmail(login + "@vr.com.br");
            u.setPerfil(perfil);
            u.setAtivo(true);
            usuarioRepo.save(u);
        }
        return login;
    }
}
