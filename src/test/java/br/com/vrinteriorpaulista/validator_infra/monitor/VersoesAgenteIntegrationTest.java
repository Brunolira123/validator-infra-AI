package br.com.vrinteriorpaulista.validator_infra.monitor;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.enums.Perfil;
import br.com.vrinteriorpaulista.validator_infra.monitor.entity.ClienteMonitorado;
import br.com.vrinteriorpaulista.validator_infra.monitor.repository.ClienteMonitoradoRepository;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DiscordNotifier;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DockerHubVersoes;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DockerHubVersoes.VersaoPublicada;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DockerHubVersoes.VersoesPublicadas;
import br.com.vrinteriorpaulista.validator_infra.repository.UsuarioRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/monitor/agente/versoes e a validação da versão alvo contra o Docker Hub (mockado).
 * As versões 0.0.x não aparecem em nenhum outro teste: as contagens globais (desatualizados, piloto) ficam
 * só com os clientes daqui, que são desativados no fim.
 */
@IntegrationTest
class VersoesAgenteIntegrationTest {

    private static final String CAMINHO = "/api/monitor/agente/versoes";
    private static final Instant PUBLICADA = Instant.parse("2026-11-13T14:10:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarioRepo;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ClienteMonitoradoRepository clienteRepo;

    @MockitoBean
    private DockerHubVersoes dockerHub;

    @MockitoBean
    private DiscordNotifier discord;

    private String admin;
    private String prefixo;
    private final List<Cliente> criados = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        admin = token("admin", "admin");
        prefixo = "Versoes " + UUID.randomUUID().toString().substring(0, 8);
        publicadas(true, "0.0.4-rc.1", "0.0.3", "0.0.2", "0.0.1");
    }

    @AfterEach
    void desativarOsCriados() throws Exception {
        for (Cliente c : criados) {
            mockMvc.perform(post("/api/monitor/clientes/{id}/desativar", c.id()).header(HttpHeaders.AUTHORIZATION, admin));
        }
    }

    // ---- Endpoint ----

    @Test
    void contagensPorVersao() throws Exception {
        cadastrar("A", "0.0.3");
        Cliente outroNa3 = cadastrar("B", "0.0.3");
        Cliente na2 = cadastrar("C", "0.0.2");
        Cliente na1 = cadastrar("D", "0.0.1");
        cadastrar("E sem versão", null);
        Cliente inativoNa1 = cadastrar("F inativo", "0.0.1");

        // falhas: último resultado do updater por (cliente, versão)
        resultado(na2, "0.0.3", "FALHOU");                  // conta para 0.0.3
        resultado(na1, "0.0.3", "ROLLBACK");
        resultado(na1, "0.0.3", "ATUALIZADO");              // última foi ok: sai da conta
        resultado(na1, "0.0.2", "FALHOU");                  // conta para 0.0.2
        resultado(outroNa3, "0.0.2", "ROLLBACK");           // conta para 0.0.2
        resultado(inativoNa1, "0.0.3", "FALHOU");           // inativo: não conta
        desativar(inativoNa1);

        versoes()
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.maisNova").value("0.0.3"))
                .andExpect(jsonPath("$.versoes[*].versao").value(contains("0.0.4-rc.1", "0.0.3", "0.0.2", "0.0.1")))
                .andExpect(jsonPath("$.versoes[0].preRelease").value(true))
                .andExpect(jsonPath("$.versoes[0].clientesNaVersao").value(0))
                .andExpect(jsonPath("$.versoes[1].preRelease").value(false))
                .andExpect(jsonPath("$.versoes[1].publicadaEm").value("2026-11-13T14:10:00Z"))
                .andExpect(jsonPath("$.versoes[1].clientesNaVersao").value(2))
                .andExpect(jsonPath("$.versoes[1].falhas").value(1))
                .andExpect(jsonPath("$.versoes[2].clientesNaVersao").value(1))
                .andExpect(jsonPath("$.versoes[2].falhas").value(2))
                .andExpect(jsonPath("$.versoes[3].clientesNaVersao").value(1))
                .andExpect(jsonPath("$.versoes[3].falhas").value(0))
                // 0.0.2 e 0.0.1 (ativos); sem versão e inativo não contam
                .andExpect(jsonPath("$.clientesDesatualizados").value(2))
                .andExpect(jsonPath("$.pilotoPendente").value(false));
    }

    @Test
    void pilotoPendente() throws Exception {
        Cliente piloto = cadastrar("Piloto", "0.0.2");
        Cliente pilotoEmDia = cadastrar("Piloto em dia", "0.0.3");
        piloto(piloto);
        piloto(pilotoEmDia);
        versoes().andExpect(jsonPath("$.pilotoPendente").value(true));

        // Com versão alvo definida deixa de estar pendente
        definirVersaoAlvo(piloto, "0.0.3").andExpect(status().isNoContent());
        versoes().andExpect(jsonPath("$.pilotoPendente").value(false));
    }

    @Test
    void fonteIndisponivel() throws Exception {
        cadastrar("Qualquer", "0.0.1");
        publicadas(false);

        versoes()
                .andExpect(jsonPath("$.fonteDisponivel").value(false))
                .andExpect(jsonPath("$.maisNova").doesNotExist())
                .andExpect(jsonPath("$.versoes").isEmpty())
                .andExpect(jsonPath("$.clientesDesatualizados").value(0))
                .andExpect(jsonPath("$.pilotoPendente").value(false));
    }

    @Test
    void permissoes() throws Exception {
        Cliente c = cadastrar("Permissão", "0.0.1");
        mockMvc.perform(get(CAMINHO).header(HttpHeaders.AUTHORIZATION, token(usuario(Perfil.DIRETORIA), "senha123")))
                .andExpect(status().isOk());
        for (Perfil perfil : List.of(Perfil.SUPORTE, Perfil.COMERCIAL, Perfil.TECNICO, Perfil.PROJETOS)) {
            mockMvc.perform(get(CAMINHO).header(HttpHeaders.AUTHORIZATION, token(usuario(perfil), "senha123")))
                    .andExpect(status().isForbidden());
        }
        // O token do agente não abre o endpoint do portal
        mockMvc.perform(get(CAMINHO).header(HttpHeaders.AUTHORIZATION, c.agente())).andExpect(status().isForbidden());
        mockMvc.perform(get(CAMINHO)).andExpect(status().isUnauthorized());
        // E a regra do agente segue valendo para o resto do caminho
        mockMvc.perform(get("/api/monitor/agente/pedidos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isForbidden());
    }

    // ---- Validação da versão alvo ----

    @Test
    void comFonteDisponivelSoAceitaVersaoPublicada() throws Exception {
        Cliente c = cadastrar("Validação", "0.0.1");

        definirVersaoAlvo(c, "0.0.9")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Versão 0.0.9 não está publicada no Docker Hub (a mais nova é 0.0.3)"));
        definirVersaoAlvo(c, "0.0.3").andExpect(status().isNoContent());
        definirVersaoAlvo(c, "0.0.4-rc.1").andExpect(status().isNoContent());
        // null continua cancelando
        mockMvc.perform(put("/api/monitor/suporte/clientes/{id}/agente/versao-alvo", c.id())
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"versao\":null}"))
                .andExpect(status().isNoContent());

        lote(c, "0.0.9")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("0.0.9 não está publicada")));
        lote(c, "0.0.3").andExpect(status().isOk()).andExpect(jsonPath("$.marcados").value(1));
        assertThat(clienteRepo.findById(c.id()).orElseThrow().getVersaoAlvoAgente()).isEqualTo("0.0.3");
    }

    @Test
    void comFonteIndisponivelAceitaQualquerVersaoNoFormato() throws Exception {
        Cliente c = cadastrar("Sem fonte", "0.0.1");
        publicadas(false);

        definirVersaoAlvo(c, "0.0.9").andExpect(status().isNoContent());
        lote(c, "0.0.8").andExpect(status().isOk()).andExpect(jsonPath("$.marcados").value(1));
        assertThat(clienteRepo.findById(c.id()).orElseThrow().getVersaoAlvoAgente()).isEqualTo("0.0.8");
        // A regex continua valendo
        definirVersaoAlvo(c, "v0.0.9").andExpect(status().isBadRequest());
        lote(c, "latest").andExpect(status().isBadRequest());
    }

    // ---- Helpers ----

    private record Cliente(Long id, String agente) {}

    private void publicadas(boolean disponivel, String... versoes) {
        List<VersaoPublicada> lista = java.util.stream.Stream.of(versoes)
                .map(v -> new VersaoPublicada(v, PUBLICADA, v.contains("-")))
                .toList();
        when(dockerHub.listar()).thenReturn(new VersoesPublicadas(disponivel, lista));
    }

    private Cliente cadastrar(String nome, String versaoAgente) throws Exception {
        String resposta = mockMvc.perform(post("/api/monitor/clientes")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"" + prefixo + " " + nome + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Cliente c = new Cliente(((Number) JsonPath.read(resposta, "$.cliente.id")).longValue(),
                "Agente " + JsonPath.read(resposta, "$.token"));
        if (versaoAgente != null) {
            ClienteMonitorado m = clienteRepo.findById(c.id()).orElseThrow();
            m.setVersaoAgente(versaoAgente);
            clienteRepo.save(m);
        }
        criados.add(c);
        return c;
    }

    private void desativar(Cliente c) throws Exception {
        mockMvc.perform(post("/api/monitor/clientes/{id}/desativar", c.id()).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        criados.remove(c);
    }

    private void piloto(Cliente c) throws Exception {
        mockMvc.perform(put("/api/monitor/suporte/clientes/{id}/piloto", c.id())
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"piloto\":true}"))
                .andExpect(status().isNoContent());
    }

    private void resultado(Cliente c, String versaoAlvo, String status) throws Exception {
        mockMvc.perform(post("/api/monitor/agente/atualizacao/resultado")
                        .header(HttpHeaders.AUTHORIZATION, c.agente())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"versaoAlvo\":\"%s\",\"status\":\"%s\"}".formatted(versaoAlvo, status)))
                .andExpect(status().isNoContent());
    }

    private ResultActions versoes() throws Exception {
        return mockMvc.perform(get(CAMINHO).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk());
    }

    private ResultActions definirVersaoAlvo(Cliente c, String versao) throws Exception {
        return mockMvc.perform(put("/api/monitor/suporte/clientes/{id}/agente/versao-alvo", c.id())
                .header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"versao\":\"" + versao + "\"}"));
    }

    private ResultActions lote(Cliente c, String versao) throws Exception {
        return mockMvc.perform(post("/api/monitor/suporte/agente/versao-alvo")
                .header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"versao\":\"%s\",\"escopo\":\"IDS\",\"ids\":[%d]}".formatted(versao, c.id())));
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
        String login = "versoes." + perfil.name().toLowerCase();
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
