package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.enums.Perfil;
import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.repository.UsuarioRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Endpoints do módulo TI com o GlpiClient mockado devolvendo as fixtures da amostra real.
 */
@IntegrationTest
class TiIntegrationTest {

    private static final Instant LIDO_EM = Instant.parse("2026-11-27T15:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UsuarioRepository usuarioRepo;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private GlpiClient glpi;

    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = token("admin", "admin");
        when(glpi.computadores()).thenReturn(new DadoGlpi<>(Fixtures.computadores(), true, LIDO_EM));
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, new DadoGlpi<>(Fixtures.json("ficha.json"), true, LIDO_EM)));
        when(glpi.sistemasOperacionais()).thenAnswer(i -> new DadoGlpi<>(Fixtures.sistemasLote(), true, LIDO_EM));
        when(glpi.ficha(1)).thenAnswer(i -> new DadoGlpi<>(Fixtures.ficha(), true, LIDO_EM));
    }

    // ---- Perfis ----

    @ParameterizedTest
    @EnumSource(value = Perfil.class, names = {"ADMIN", "DIRETORIA"})
    void adminEDiretoriaPassam(Perfil perfil) throws Exception {
        String t = token(usuario(perfil), "senha123");
        for (MockHttpServletRequestBuilder req : todosOsEndpoints()) {
            mockMvc.perform(req.header(HttpHeaders.AUTHORIZATION, t)).andExpect(status().isOk());
        }
    }

    @ParameterizedTest
    @EnumSource(value = Perfil.class, names = {"ADMIN", "DIRETORIA"}, mode = EnumSource.Mode.EXCLUDE)
    void outrosPerfisRecebem403(Perfil perfil) throws Exception {
        String t = token(usuario(perfil), "senha123");
        for (MockHttpServletRequestBuilder req : todosOsEndpoints()) {
            mockMvc.perform(req.header(HttpHeaders.AUTHORIZATION, t)).andExpect(status().isForbidden());
        }
    }

    @Test
    void semTokenRecebe401() throws Exception {
        mockMvc.perform(get("/api/ti/equipamentos")).andExpect(status().isUnauthorized());
    }

    // ---- Lista e ficha ----

    @Test
    void lista() throws Exception {
        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.atualizadoEm").value("2026-11-27T15:00:00Z"))
                .andExpect(jsonPath("$.itens", hasSize(1)))
                .andExpect(jsonPath("$.itens[0].id").value(1))
                .andExpect(jsonPath("$.itens[0].nome").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.itens[0].tipo").value("Notebook"))
                .andExpect(jsonPath("$.itens[0].serie").value("SERIE-TESTE-001"))
                .andExpect(jsonPath("$.itens[0].patrimonio").doesNotExist())
                .andExpect(jsonPath("$.itens[0].usuario").value("joao.silva"))
                .andExpect(jsonPath("$.itens[0].usuarioOrigem").value("LOGADO"))
                .andExpect(jsonPath("$.itens[0].ultimaColeta").value("2026-11-27T11:09:23"))
                .andExpect(jsonPath("$.itens[0].sistema").value("Microsoft Windows 11 Pro 25H2"))
                .andExpect(jsonPath("$.itens[0].discoUsoPct").value(92))
                .andExpect(jsonPath("$.itens[0].status").value("PROBLEMA"))
                .andExpect(jsonPath("$.itens[0].alertas[0].tipo").value("DISCO_CHEIO"))
                .andExpect(jsonPath("$.itens[0].alertas[0].nivel").value("PROBLEMA"))
                .andExpect(jsonPath("$.itens[0].alertas[*].tipo", hasItem("SEM_PATRIMONIO")));
    }

    @Test
    void listaComGlpiForaSinalizaOCache() throws Exception {
        Instant antigo = Instant.parse("2026-11-27T13:00:00Z");
        when(glpi.computadores()).thenReturn(new DadoGlpi<>(Fixtures.computadores(), false, antigo));

        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(false))
                .andExpect(jsonPath("$.atualizadoEm").value("2026-11-27T13:00:00Z"));
    }

    @Test
    void fichaSemFichaNoCacheMostraSoOCabecalho() throws Exception {
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, new DadoGlpi<>(null, false, null)));

        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(false))
                .andExpect(jsonPath("$.itens[0].nome").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.itens[0].sistema").value("Microsoft Windows 11 Pro 25H2"))
                .andExpect(jsonPath("$.itens[0].discoUsoPct").doesNotExist());
    }

    @Test
    void listaSemOSoDoLoteSaiSemSistema() throws Exception {
        when(glpi.sistemasOperacionais()).thenThrow(new ServicoIndisponivelException("GLPI indisponível", null));

        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(false))
                .andExpect(jsonPath("$.itens[0].sistema").doesNotExist())
                .andExpect(jsonPath("$.itens[0].discoUsoPct").value(92));
    }

    @Test
    void ficha() throws Exception {
        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.nome").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.status").value("PROBLEMA"))
                .andExpect(jsonPath("$.hardware.processador.nucleos").value(4))
                .andExpect(jsonPath("$.hardware.memoria.totalMb").value(16384))
                .andExpect(jsonPath("$.hardware.bateria.fabricadaEm").value("2019-05-16"))
                .andExpect(jsonPath("$.discos[0].pontoMontagem").value("C:"))
                .andExpect(jsonPath("$.discos[0].usoPct").value(92))
                .andExpect(jsonPath("$.discos[0].criptografia.ferramenta").value("BitLocker"))
                .andExpect(jsonPath("$.sistemaOperacional.versao").value("25H2"))
                .andExpect(jsonPath("$.antivirus[0].nome").value("Windows Defender"))
                .andExpect(jsonPath("$.rede[*].nome", not(hasItem(containsString("OpenVPN")))))
                .andExpect(jsonPath("$.aquisicao.notaFiscal").doesNotExist())
                .andExpect(jsonPath("$.softwaresOcultos").value(61))
                .andExpect(jsonPath("$.softwares[?(@.categoria == 'system')]", empty()))
                .andExpect(jsonPath("$.softwares[*].nome", hasItem("Google Chrome")));
    }

    @Test
    void fichaComSistema() throws Exception {
        mockMvc.perform(get("/api/ti/equipamentos/1").param("incluirSistema", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.softwaresOcultos").value(0))
                .andExpect(jsonPath("$.softwares[?(@.categoria == 'system')]", hasSize(61)));
    }

    @Test
    void fichaInexistente() throws Exception {
        when(glpi.ficha(99)).thenThrow(new jakarta.persistence.EntityNotFoundException("Equipamento não encontrado no GLPI"));

        mockMvc.perform(get("/api/ti/equipamentos/99").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
    }

    // ---- Alertas e softwares ----

    @Test
    void alertasAgrupadosPorTipo() throws Exception {
        mockMvc.perform(get("/api/ti/alertas").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grupos[0].tipo").value("DISCO_CHEIO"))
                .andExpect(jsonPath("$.grupos[0].nivel").value("PROBLEMA"))
                .andExpect(jsonPath("$.grupos[0].total").value(1))
                .andExpect(jsonPath("$.grupos[0].itens[0].equipamentoId").value(1))
                .andExpect(jsonPath("$.grupos[0].itens[0].equipamento").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.grupos[0].itens[0].mensagem", containsString("C: 92%")))
                .andExpect(jsonPath("$.grupos[*].tipo", hasItem("SEM_PATRIMONIO")));
    }

    @Test
    void buscaDeSoftware() throws Exception {
        mockMvc.perform(get("/api/ti/softwares").param("busca", "CHROME").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.busca").value("CHROME"))
                .andExpect(jsonPath("$.itens", hasSize(1)))
                .andExpect(jsonPath("$.itens[0].equipamentoId").value(1))
                .andExpect(jsonPath("$.itens[0].usuario").value("joao.silva"))
                .andExpect(jsonPath("$.itens[0].software").value("Google Chrome"))
                .andExpect(jsonPath("$.itens[0].versao").value("158.0.8127.37"));

        mockMvc.perform(get("/api/ti/softwares").param("busca", "anydesk").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens", empty()));
    }

    @Test
    void buscaDeSoftwareOcultaSistemaPorPadrao() throws Exception {
        // "Narrador" só existe na categoria system
        mockMvc.perform(get("/api/ti/softwares").param("busca", "narrador").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens", empty()));
        mockMvc.perform(get("/api/ti/softwares").param("busca", "narrador").param("incluirSistema", "true")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens", hasSize(1)));
    }

    @Test
    void buscaCurtaDemais() throws Exception {
        mockMvc.perform(get("/api/ti/softwares").param("busca", " a ").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
    }

    // ---- Mapa ----

    @Test
    void putDoMapaSeguidoDeGetDevolveOQueFoiGravado() throws Exception {
        String mapa = "[{\"glpiId\":7,\"x\":30.0,\"y\":40.5},{\"glpiId\":1,\"x\":10.5,\"y\":20.0}]";

        mockMvc.perform(put("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(mapa))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));

        mockMvc.perform(get("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].glpiId").value(1))
                .andExpect(jsonPath("$[0].x").value(10.5))
                .andExpect(jsonPath("$[0].y").value(20.0))
                .andExpect(jsonPath("$[1].glpiId").value(7))
                .andExpect(jsonPath("$[1].x").value(30.0))
                .andExpect(jsonPath("$[1].y").value(40.5));

        // O PUT substitui o mapa inteiro
        mockMvc.perform(put("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("[{\"glpiId\":7,\"x\":1,\"y\":2}]"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].glpiId").value(7))
                .andExpect(jsonPath("$[*].glpiId", everyItem(org.hamcrest.Matchers.is(7))));
    }

    @Test
    void mapaInvalido() throws Exception {
        mockMvc.perform(put("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"glpiId\":1,\"x\":1,\"y\":2},{\"glpiId\":1,\"x\":3,\"y\":4}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("mais de uma vez")));
        mockMvc.perform(put("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("[{\"glpiId\":1,\"x\":1}]"))
                .andExpect(status().isBadRequest());
    }

    // ---- Apoio ----

    private static MockHttpServletRequestBuilder[] todosOsEndpoints() {
        return new MockHttpServletRequestBuilder[]{
                get("/api/ti/equipamentos"),
                get("/api/ti/equipamentos/1"),
                get("/api/ti/alertas"),
                get("/api/ti/softwares").param("busca", "chrome"),
                get("/api/ti/mapa"),
                put("/api/ti/mapa").contentType(MediaType.APPLICATION_JSON).content("[]")
        };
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
        String login = "ti." + perfil.name().toLowerCase();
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
