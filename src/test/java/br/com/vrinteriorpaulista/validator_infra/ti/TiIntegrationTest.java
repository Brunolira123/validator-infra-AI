package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.enums.Perfil;
import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.repository.UsuarioRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiRecusouException;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiSemPermissaoException;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.MesaRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ItemDepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Departamento;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ParametroTiRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DepartamentoService;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

    @Autowired
    private ResponsavelRepository responsavelRepo;

    @Autowired
    private DepartamentoRepository departamentoRepo;

    @Autowired
    private ColaboradorRepository colaboradorRepo;

    @Autowired
    private ItemDepartamentoRepository itemDepartamentoRepo;

    @Autowired
    private TermoRepository termoRepo;

    @Autowired
    private AlteracaoRepository alteracaoRepo;

    @Autowired
    private MesaRepository mesaRepo;

    @Autowired
    private ParametroTiRepository parametroRepo;

    @Autowired
    private DepartamentoService departamentoService;

    @MockitoBean
    private GlpiClient glpi;

    private String admin;

    private static final String ESTADOS = "[{\"id\":2,\"name\":\"Estoque\",\"completename\":\"Estoque\",\"is_visible_computer\":1},"
            + "{\"id\":1,\"name\":\"Em uso\",\"completename\":\"Em uso\",\"is_visible_computer\":1},"
            + "{\"id\":3,\"name\":\"Rede\",\"completename\":\"Rede\",\"is_visible_computer\":0}]";
    private static final String FORNECEDORES = "[{\"id\":3,\"name\":\"Dell Computadores\"},{\"id\":4,\"name\":\"Kabum\"},"
            + "{\"id\":5,\"name\":\"Antiga\",\"is_deleted\":1}]";
    /** Estado do computador 1 no GLPI antes da edição: sem patrimônio, sem estado, sem infocom. */
    private static final String ATUAL_VAZIO = "{\"id\":1,\"otherserial\":null,\"states_id\":0,\"_infocoms\":[]}";
    private static final String ATUAL_PREENCHIDO = "{\"id\":1,\"otherserial\":\"000143\",\"states_id\":1,\"_infocoms\":"
            + "[{\"id\":7,\"buy_date\":\"2023-03-15\",\"value\":\"5890.0000\",\"bill\":\"18.442\","
            + "\"warranty_date\":\"2023-03-15\",\"warranty_duration\":36,\"suppliers_id\":3}]}";

    @BeforeEach
    void setUp() throws Exception {
        admin = token("admin", "admin");
        alteracaoRepo.deleteAll();
        responsavelRepo.deleteAll();
        departamentoRepo.deleteAll();
        itemDepartamentoRepo.deleteAll();
        termoRepo.deleteAll();
        colaboradorRepo.deleteAll();
        mesaRepo.deleteAll();
        when(glpi.computadores()).thenReturn(new DadoGlpi<>(Fixtures.computadores(), true, LIDO_EM));
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, new DadoGlpi<>(Fixtures.json("ficha.json"), true, LIDO_EM)));
        when(glpi.sistemasOperacionais()).thenAnswer(i -> new DadoGlpi<>(Fixtures.sistemasLote(), true, LIDO_EM));
        when(glpi.firmwares()).thenAnswer(i -> new DadoGlpi<>(Fixtures.firmwares(), true, LIDO_EM));
        when(glpi.estados()).thenAnswer(i -> new DadoGlpi<>(json(ESTADOS), true, LIDO_EM));
        when(glpi.fornecedores()).thenAnswer(i -> new DadoGlpi<>(json(FORNECEDORES), true, LIDO_EM));
        when(glpi.ficha(1)).thenAnswer(i -> new DadoGlpi<>(Fixtures.fichaComHistorico(), true, LIDO_EM));
        when(glpi.computadorAtual(1)).thenAnswer(i -> json(ATUAL_VAZIO));
        when(glpi.fornecedorPorNome(any())).thenReturn(3);
        // 1.12: sem periféricos, monitores nem impressoras nestes testes
        when(glpi.itens(any())).thenAnswer(i -> new DadoGlpi<>(json("[]"), true, LIDO_EM));
        when(glpi.ligacoes()).thenAnswer(i -> new DadoGlpi<>(json("[]"), true, LIDO_EM));
        when(glpi.infocoms()).thenAnswer(i -> new DadoGlpi<>(json("[]"), true, LIDO_EM));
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
                .andExpect(jsonPath("$.itens[0].tipoOriginal").doesNotExist())
                .andExpect(jsonPath("$.itens[0].serie").value("SERIE-TESTE-001"))
                .andExpect(jsonPath("$.itens[0].patrimonio").doesNotExist())
                .andExpect(jsonPath("$.itens[0].usuario").value("joao.silva"))
                .andExpect(jsonPath("$.itens[0].usuarioOrigem").value("LOGADO"))
                .andExpect(jsonPath("$.itens[0].usuarioLogado").value("joao.silva"))
                .andExpect(jsonPath("$.itens[0].responsavel").doesNotExist())
                .andExpect(jsonPath("$.itens[0].sala").doesNotExist())
                .andExpect(jsonPath("$.itens[0].estado").doesNotExist())
                .andExpect(jsonPath("$.itens[0].idadeAnos", greaterThanOrEqualTo(7)))
                .andExpect(jsonPath("$.itens[0].idadeOrigem").value("BIOS"))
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
                // 1.14: componentes (runtimes, KBs, SDKs) ocultos; Componentes e Drivers fora da contagem
                .andExpect(jsonPath("$.softwaresOcultos").value(332))
                .andExpect(jsonPath("$.softwares[?(@.grupo == 'Componentes')]", empty()))
                .andExpect(jsonPath("$.contagemPorGrupo.Componentes").doesNotExist())
                .andExpect(jsonPath("$.contagemPorGrupo.Drivers").doesNotExist())
                .andExpect(jsonPath("$.contagemPorGrupo.Desenvolvimento").value(13))
                .andExpect(jsonPath("$.gruposQueImportam", contains("VR Software", "Office", "Navegadores", "Acesso remoto",
                        "Banco de dados", "Segurança", "Desenvolvimento")))
                // só os volumes monitorados e da nuvem; recuperação, DELLSUPPORT e partições sem letra à parte
                .andExpect(jsonPath("$.discos[*].pontoMontagem", contains("C:", "D:", "G:")))
                .andExpect(jsonPath("$.discosSistema[*].nome", containsInAnyOrder("Local Disk", "DELLSUPPORT", "Local Disk")))
                .andExpect(jsonPath("$.hardware.processador.modeloCurto").value("Core i5-8265U"))
                .andExpect(jsonPath("$.softwares[?(@.categoria == 'system')]", empty()))
                .andExpect(jsonPath("$.softwares[*].nome", hasItem("Google Chrome")))
                .andExpect(jsonPath("$.softwares[?(@.nome == 'Google Chrome')].grupo", hasItem("Navegadores")))
                .andExpect(jsonPath("$.contagemPorGrupo.Office", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.contagemPorGrupo.Navegadores", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.hardware.discosFisicos[0].tipo").value("SSD"))
                .andExpect(jsonPath("$.hardware.placasVideo[0].modelo").value("Intel(R) UHD Graphics 620"))
                .andExpect(jsonPath("$.hardware.firmware.versao").value("1.10.0"))
                .andExpect(jsonPath("$.hardware.firmware.data").value("2019-04-10"))
                .andExpect(jsonPath("$.hardware.monitores[0].nome").value("DELL P2419H"))
                .andExpect(jsonPath("$.discos[?(@.pontoMontagem == 'G:')].nuvem", hasItem(true)))
                .andExpect(jsonPath("$.rede", hasSize(1)))
                .andExpect(jsonPath("$.rede[0].ipv4[0]").value("10.20.30.45"))
                .andExpect(jsonPath("$.rede[0].ipv6", hasSize(2)))
                .andExpect(jsonPath("$.estadoId").doesNotExist())
                .andExpect(jsonPath("$.historico[0].descricao").value("Patrimônio: — → 000143"))
                .andExpect(jsonPath("$.historico[*].descricao", hasItem("Memória 8 GB adicionada (DDR4 - 2667 - SODIMM)")))
                .andExpect(jsonPath("$.historico[*].descricao", hasItem("Disco trocado: TOSHIBA MQ01ABF050 → KINGSTON SNV2S50")))
                .andExpect(jsonPath("$.historico[*].origem", everyItem(org.hamcrest.Matchers.is("GLPI"))));
    }

    @Test
    void historicoJuntaPortalEGlpiSemRepetirAMesmaGravacao() throws Exception {
        // a gravação do portal às 15:00 (SP) aparece no GLPI às 15:00:30 como "Patrimônio: — → 000143"
        alteracaoRepo.save(new Alteracao(1, "patrimonio", null, "000143", "carla.dias", Instant.parse("2026-11-27T18:00:00Z")));
        dono("Computer", 1, "Carlos Mendes", LocalDate.of(2025, 3, 2), null, null, null);

        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.historico[0].descricao").value("Patrimônio: — → 000143"))
                .andExpect(jsonPath("$.historico[0].origem").value("PORTAL"))
                .andExpect(jsonPath("$.historico[0].usuario").value("carla.dias"))
                .andExpect(jsonPath("$.historico[0].em").value("2026-11-27T15:00:00"))
                .andExpect(jsonPath("$.historico[?(@.descricao == 'Patrimônio: — → 000143')]", hasSize(1)))
                .andExpect(jsonPath("$.historico[?(@.descricao == 'Entregue a Carlos Mendes')].em", hasItem("2025-03-02T00:00:00")))
                .andExpect(jsonPath("$.responsavel.nome").value("Carlos Mendes"));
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

    @Test
    void buscaMarcaQuemEstaNumaVersaoMaisAntiga() throws Exception {
        doisComputadoresComChromeEmVersoesDiferentes();

        mockMvc.perform(get("/api/ti/softwares").param("busca", "chrome").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens", hasSize(2)))
                .andExpect(jsonPath("$.itens[?(@.equipamentoId == 1)].versaoMaisAntiga", hasItem(false)))
                .andExpect(jsonPath("$.itens[?(@.equipamentoId == 2)].versaoMaisAntiga", hasItem(true)))
                .andExpect(jsonPath("$.itens[?(@.equipamentoId == 2)].versao", hasItem("99.0.1")))
                .andExpect(jsonPath("$.itens[0].programa").value("Google Chrome"))
                .andExpect(jsonPath("$.itens[0].grupo").value("Navegadores"));
    }

    @Test
    void visaoGeralDeSoftwares() throws Exception {
        doisComputadoresComChromeEmVersoesDiferentes();

        mockMvc.perform(get("/api/ti/softwares/visao-geral").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalComputadores").value(2))
                .andExpect(jsonPath("$.totalProgramas", greaterThanOrEqualTo(100)))
                .andExpect(jsonPath("$.grupos[0].grupo").value("VR Software"))
                .andExpect(jsonPath("$.grupos[-1:].grupo", hasItem("Outros")))
                .andExpect(jsonPath("$.grupos[?(@.grupo == 'Navegadores')].programas[0].nome", hasItem("Google Chrome")))
                .andExpect(jsonPath("$.grupos[?(@.grupo == 'Navegadores')].programas[0].computadores", hasItem(2)))
                .andExpect(jsonPath("$.grupos[?(@.grupo == 'Navegadores')].programas[0].versoes[0]", hasItem("158.0.8127.37")))
                .andExpect(jsonPath("$.grupos[?(@.grupo == 'Navegadores')].programas[0].versoes[1]", hasItem("99.0.1")))
                // juntou "LibreOffice 25.2.3.2" pelo nome sem a versão
                .andExpect(jsonPath("$.grupos[?(@.grupo == 'Office')].programas[*].nome", hasItem("LibreOffice")))
                .andExpect(jsonPath("$..programas[?(@.nome == 'Narrador')]", empty()));
    }

    // ---- Resumo ----

    @Test
    void resumoDoEscritorio() throws Exception {
        LocalDate hoje = LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
        ObjectNode ficha = (ObjectNode) Fixtures.json("ficha.json");
        // coleta de 1 h atrás (UTC, como o GLPI grava): sem alerta de coleta
        ficha.put("last_inventory_update", java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusHours(1)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        ficha.put("otherserial", "000143");
        // comprado há 6 anos, garantia de 72 meses que vence em 30 dias
        ficha.putObject("_infocoms").put("buy_date", hoje.minusYears(6).toString()).put("value", "4599.9000")
                .put("warranty_date", hoje.plusDays(30).minusMonths(72).toString()).put("warranty_duration", 72);
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, new DadoGlpi<>(ficha, true, LIDO_EM)));

        mockMvc.perform(get("/api/ti/resumo").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.porStatus.PROBLEMA").value(1))
                .andExpect(jsonPath("$.porStatus.OK").value(0))
                .andExpect(jsonPath("$.porStatus.ATENCAO").value(0))
                .andExpect(jsonPath("$.porStatus.SEM_COLETA").value(0))
                .andExpect(jsonPath("$.valorParque").value(4599.9))
                .andExpect(jsonPath("$.comMaisDe5Anos").value(1))
                .andExpect(jsonPath("$.garantiaVencendo60d").value(1))
                .andExpect(jsonPath("$.garantiaVencida").value(0))
                .andExpect(jsonPath("$.semPatrimonio").value(0))
                .andExpect(jsonPath("$.discoCheio").value(1))
                .andExpect(jsonPath("$.semColeta3d").value(0));
    }

    // ---- Patrimônio ----

    @Test
    void cadastraOPatrimonioCompletoNoGlpiENoPortal() throws Exception {
        String corpo = """
                {"patrimonio": "000143", "estadoId": 1, "responsavel": "Carlos Mendes", "responsavelDesde": "2025-03-02",
                 "aquisicao": {"dataCompra": "2023-03-15", "fornecedor": "dell computadores", "notaFiscal": "18.442",
                               "valor": 5890, "garantiaInicio": "2023-03-15", "garantiaMeses": 36}}
                """;

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.responsavel.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.responsavel.desde").value("2025-03-02"))
                .andExpect(jsonPath("$.historico[?(@.origem == 'PORTAL')].descricao", hasItem("Patrimônio: — → 000143")));

        ArgumentCaptor<Map<String, Object>> computador = ArgumentCaptor.captor();
        verify(glpi).atualizarComputador(eq(1), computador.capture());
        assertThat(computador.getValue()).containsExactlyInAnyOrderEntriesOf(Map.of("otherserial", "000143", "states_id", 1));

        ArgumentCaptor<Map<String, Object>> infocom = ArgumentCaptor.captor();
        verify(glpi).gravarInfocom(eq(1), isNull(), infocom.capture()); // sem infocom: cria
        assertThat(infocom.getValue()).containsEntry("buy_date", "2023-03-15").containsEntry("bill", "18.442")
                .containsEntry("warranty_date", "2023-03-15").containsEntry("warranty_duration", 36)
                .containsEntry("suppliers_id", 3);
        assertThat(new BigDecimal(infocom.getValue().get("value").toString())).isEqualByComparingTo("5890");
        verify(glpi).fornecedorPorNome("dell computadores");
        verify(glpi, atLeastOnce()).invalidar(1);

        mockMvc.perform(get("/api/ti/equipamentos/1/alteracoes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(10))) // patrimônio, estado, responsável, desde e 6 da aquisição
                .andExpect(jsonPath("$[*].usuario", everyItem(org.hamcrest.Matchers.is("admin"))))
                .andExpect(jsonPath("$[?(@.campo == 'estado')].para", hasItem("Em uso")))
                .andExpect(jsonPath("$[?(@.campo == 'aquisicao.valor')].para", hasItem("R$ 5.890,00")))
                .andExpect(jsonPath("$[?(@.campo == 'aquisicao.garantia')].para", hasItem("36 meses")))
                .andExpect(jsonPath("$[?(@.campo == 'aquisicao.dataCompra')].para", hasItem("15/03/2023")))
                .andExpect(jsonPath("$[?(@.campo == 'responsavel')].de", hasItem(org.hamcrest.Matchers.nullValue())));
    }

    @Test
    void putParcialSoMudaOQueVeioENullApaga() throws Exception {
        when(glpi.computadorAtual(1)).thenAnswer(i -> json(ATUAL_PREENCHIDO));

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aquisicao\": {\"notaFiscal\": null, \"garantiaVitalicia\": true}}"))
                .andExpect(status().isOk());

        verify(glpi, never()).atualizarComputador(anyInt(), any());
        verify(glpi, never()).fornecedorPorNome(any());
        ArgumentCaptor<Map<String, Object>> infocom = ArgumentCaptor.captor();
        verify(glpi).gravarInfocom(eq(1), eq(7), infocom.capture()); // já existe: atualiza a 7
        assertThat(infocom.getValue()).containsExactlyInAnyOrderEntriesOf(Map.of("bill", "", "warranty_duration", -1));

        List<Alteracao> auditoria = alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(1);
        assertThat(auditoria).extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("aquisicao.notaFiscal", "18.442", null),
                        tuple("aquisicao.garantia", "36 meses", "vitalícia"));
    }

    @Test
    void semMudancaNaoGravaNada() throws Exception {
        when(glpi.computadorAtual(1)).thenAnswer(i -> json(ATUAL_PREENCHIDO));

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patrimonio\": \"000143\", \"estadoId\": 1, \"aquisicao\": {\"valor\": \"5890.00\", "
                                + "\"fornecedor\": \"DELL COMPUTADORES\"}}"))
                .andExpect(status().isOk());

        verify(glpi, never()).atualizarComputador(anyInt(), any());
        verify(glpi, never()).gravarInfocom(anyInt(), any(), any());
        verify(glpi, never()).fornecedorPorNome(any());
        assertThat(alteracaoRepo.count()).isZero();
    }

    @Test
    void responsavelNullApagaEAudita() throws Exception {
        dono("Computer", 1, "Carla", LocalDate.of(2024, 1, 5), "Notebook com carregador", null, null);

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel").doesNotExist());

        assertThat(responsavelRepo.findById(br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId.computador(1))).isEmpty();
        assertThat(alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(1)).extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("responsavel", "Carla", null), tuple("responsavelDesde", "05/01/2024", null),
                        tuple("responsavelObservacao", "Notebook com carregador", null));
        verify(glpi, never()).atualizarComputador(anyInt(), any());
    }

    @Test
    void trocaSoOResponsavelMantendoADataEAObservacao() throws Exception {
        dono("Computer", 1, "Carla", LocalDate.of(2024, 1, 5), "obs", null, null);

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": \"Carlos Mendes\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.responsavel.desde").value("2024-01-05"))
                .andExpect(jsonPath("$.responsavel.observacao").value("obs"));

        Responsavel r = responsavelRepo.findById(br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId.computador(1)).orElseThrow();
        assertThat(r.getAlteradoPor()).isEqualTo("admin");
        assertThat(alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(1)).singleElement()
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .isEqualTo(List.of("responsavel", "Carla", "Carlos Mendes"));
    }

    @Test
    void pedidoInvalidoNaoGravaNada() throws Exception {
        for (String corpo : new String[]{
                "{\"responsavelDesde\": \"2025-03-02\"}",          // data sem responsável
                "{\"estadoId\": 99}",                                  // estado que não existe
                "{\"patrimonio\": \"1\", \"campoErrado\": 1}",        // campo desconhecido
                "{\"aquisicao\": {\"valor\": -10}}",                   // valor negativo
                "{\"aquisicao\": {\"dataCompra\": \"15/03/2023\"}}",  // data fora do formato
                "[1, 2]"}) {
            mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        verify(glpi, never()).atualizarComputador(anyInt(), any());
        verify(glpi, never()).gravarInfocom(anyInt(), any(), any());
        assertThat(alteracaoRepo.count()).isZero();
        assertThat(responsavelRepo.count()).isZero();
    }

    @Test
    void glpiSemDireitoVira403EForaDoArVira503() throws Exception {
        doThrow(new GlpiSemPermissaoException(GlpiClientMensagens.SEM_DIREITO))
                .when(glpi).atualizarComputador(eq(1), any());

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\": \"000143\", \"responsavel\": \"Carlos\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensagem").value(GlpiClientMensagens.SEM_DIREITO));
        // nada foi gravado: nem auditoria nem responsável
        assertThat(alteracaoRepo.count()).isZero();
        assertThat(responsavelRepo.count()).isZero();

        when(glpi.computadorAtual(1)).thenThrow(new ServicoIndisponivelException("GLPI indisponível no momento. Tente novamente em instantes.", null));
        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\": \"000143\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void falhaNaInfocomDepoisDoComputadorDeixaAuditadoSoOQueMudou() throws Exception {
        doThrow(new GlpiRecusouException("O GLPI recusou criar a infocom: Data inválida"))
                .when(glpi).gravarInfocom(eq(1), any(), any());

        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patrimonio\": \"000143\", \"aquisicao\": {\"notaFiscal\": \"1\"}}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.mensagem").value("O GLPI recusou criar a infocom: Data inválida"));

        assertThat(alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(1)).extracting(Alteracao::getCampo).containsExactly("patrimonio");
        verify(glpi).invalidar(1);
    }

    @Test
    void estadosEFornecedores() throws Exception {
        mockMvc.perform(get("/api/ti/estados").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))  // "Rede" não vale para computador
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].nome").value("Em uso"))
                .andExpect(jsonPath("$[1].nome").value("Estoque"));

        mockMvc.perform(get("/api/ti/fornecedores").param("busca", "DELL").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(3))
                .andExpect(jsonPath("$[0].nome").value("Dell Computadores"));
        mockMvc.perform(get("/api/ti/fornecedores").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$", hasSize(2))); // o excluído fica de fora
    }

    // ---- Departamentos (1.14) ----

    @Test
    void departamentoVemDoColaboradorDepoisDoItemDepoisSemDepartamento() throws Exception {
        long suporte = criarDepartamento("{\"nome\":\"Suporte\",\"x\":0,\"y\":0,\"largura\":50,\"altura\":50,\"cor\":\"#ff8800\"}");
        long diretoria = criarDepartamento("{\"nome\":\"Diretoria\",\"x\":50,\"y\":0,\"largura\":50,\"altura\":50}");

        // sem responsável nem departamento no item
        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].departamento").doesNotExist());

        // departamento definido no item
        mockMvc.perform(put("/api/ti/itens/computador/1/departamento").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"departamentoId\": " + suporte + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Suporte"))
                .andExpect(jsonPath("$.origem").value("ITEM"));
        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].departamento.id").value(suporte))
                .andExpect(jsonPath("$.itens[0].departamento.cor").value("#FF8800"))
                .andExpect(jsonPath("$.itens[0].departamento.origem").value("ITEM"))
                .andExpect(jsonPath("$.itens[0].sala.nome").value("Suporte")); // alias da 1.13

        // responsável sem departamento: continua o do item
        Responsavel r = dono("Computer", 1, "Carlos Mendes", null, null, null, null);
        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.departamento.nome").value("Suporte"))
                .andExpect(jsonPath("$.departamento.origem").value("ITEM"));

        // responsável com departamento: vale o do colaborador, e o do item não pode mais ser mudado
        Colaborador carlos = colaboradorRepo.findById(r.getColaboradorId()).orElseThrow();
        carlos.setDepartamentoId(diretoria);
        colaboradorRepo.save(carlos);
        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.departamento.nome").value("Diretoria"))
                .andExpect(jsonPath("$.departamento.origem").value("COLABORADOR"));
        mockMvc.perform(put("/api/ti/itens/computador/1/departamento").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"departamentoId\": " + suporte + "}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("O departamento vem do colaborador Carlos Mendes; mude no cadastro dele"));

        // sem o responsável, volta o do item; null apaga o do item
        responsavelRepo.deleteAll();
        mockMvc.perform(put("/api/ti/itens/computador/1/departamento").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"departamentoId\": null}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ti/equipamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].departamento").doesNotExist());
        assertThat(alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(1)).extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactly(tuple("departamento", "Suporte", null), tuple("departamento", null, "Suporte"));

        // resumo por departamento: todos os departamentos, mais a linha sem departamento
        mockMvc.perform(get("/api/ti/resumo").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.porDepartamento[*].nome", contains("Diretoria", "Suporte", "Sem departamento")))
                .andExpect(jsonPath("$.porDepartamento[2].id").doesNotExist())
                .andExpect(jsonPath("$.porDepartamento[2].pcs").value(1))
                .andExpect(jsonPath("$.porDepartamento[0].pcs").value(0));

        // apagar pelo alias /salas tira o departamento do colaborador
        mockMvc.perform(delete("/api/ti/salas/" + diretoria).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        assertThat(colaboradorRepo.findById(carlos.getId()).orElseThrow().getDepartamentoId()).isNull();
        mockMvc.perform(get("/api/ti/departamentos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$[*].nome", contains("Suporte")));
    }

    @Test
    void departamentosPadraoSoNaPrimeiraVez() {
        parametroRepo.deleteAll();
        assertThat(departamentoService.criarPadroes()).isEqualTo(5);
        assertThat(departamentoRepo.findAll()).extracting(Departamento::getNome, Departamento::getY)
                .containsExactlyInAnyOrder(tuple("Suporte", 0.0), tuple("Implantação", 0.0), tuple("Comercial", 0.0),
                        tuple("Diretoria", 50.0), tuple("Estagiários", 50.0));
        // a planta inteira: 3 em cima, 2 embaixo
        double area = departamentoRepo.findAll().stream().mapToDouble(d -> d.getLargura() * d.getAltura()).sum();
        assertThat(area).isCloseTo(10_000.0, org.assertj.core.api.Assertions.within(0.01));

        // de novo, nada; nem depois de apagar todos
        assertThat(departamentoService.criarPadroes()).isZero();
        departamentoRepo.deleteAll();
        assertThat(departamentoService.criarPadroes()).isZero();
        assertThat(departamentoRepo.count()).isZero();
    }

    @Test
    void salaInvalidaOuInexistente() throws Exception {
        for (String corpo : new String[]{
                "{\"nome\":\"A\",\"x\":80,\"y\":0,\"largura\":30,\"altura\":10}",       // passa da borda
                "{\"nome\":\"\",\"x\":0,\"y\":0,\"largura\":10,\"altura\":10}",          // sem nome
                "{\"nome\":\"A\",\"x\":0,\"y\":0,\"largura\":0,\"altura\":10}",          // largura 0
                "{\"nome\":\"A\",\"x\":0,\"y\":0,\"largura\":10,\"altura\":10,\"cor\":\"laranja\"}"}) {
            mockMvc.perform(post("/api/ti/departamentos").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/ti/departamentos/999").header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/ti/salas/999").header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isNotFound());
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
                get("/api/ti/softwares/visao-geral"),
                get("/api/ti/resumo"),
                get("/api/ti/estados"),
                get("/api/ti/fornecedores").param("busca", "dell"),
                get("/api/ti/equipamentos/1/alteracoes"),
                put("/api/ti/equipamentos/1/patrimonio").contentType(MediaType.APPLICATION_JSON).content("{}"),
                get("/api/ti/salas"),
                get("/api/ti/departamentos"),
                get("/api/ti/colaboradores"),
                get("/api/ti/mapa"),
                put("/api/ti/mapa").contentType(MediaType.APPLICATION_JSON).content("[]")
        };
    }

    /** Colaborador novo com o nome, responsável pelo item (1.14: o nome mora no colaborador). */
    private Responsavel dono(String itemtype, int id, String nome, LocalDate desde, String observacao, String documento,
                             Vinculo vinculo) {
        Colaborador c = new Colaborador(nome, Instant.now());
        c.setDocumento(documento);
        c.setVinculo(vinculo);
        c = colaboradorRepo.save(c);
        return responsavelRepo.save(new Responsavel(itemtype, id, c.getId(), desde, observacao, "carla.dias", Instant.now()));
    }

    private Colaborador colaboradorDe(String itemtype, int id) {
        Responsavel r = responsavelRepo.findById(new ResponsavelId(itemtype, id)).orElseThrow();
        return colaboradorRepo.findById(r.getColaboradorId()).orElseThrow();
    }

    private long criarDepartamento(String corpo) throws Exception {
        String resposta = mockMvc.perform(post("/api/ti/departamentos").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }

    /** PC 1 da amostra (Chrome 158) e um PC 2 igual, mas com o Chrome 99.0.1. */
    private void doisComputadoresComChromeEmVersoesDiferentes() {
        ArrayNode lista = (ArrayNode) Fixtures.computadores();
        ObjectNode segundo = (ObjectNode) lista.get(0).deepCopy();
        segundo.put("id", 2).put("name", "PC TESTE 02");
        lista.add(segundo);
        ObjectNode ficha2 = (ObjectNode) Fixtures.json("ficha.json");
        ficha2.put("id", 2).put("name", "PC TESTE 02");
        for (JsonNode sw : ficha2.path("_softwares")) {
            if ("Google Chrome".equals(sw.path("softwares_id").asString(""))) {
                ((ObjectNode) sw).put("softwareversions_id", "99.0.1");
            }
        }
        when(glpi.computadores()).thenReturn(new DadoGlpi<>(lista, true, LIDO_EM));
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(
                1, new DadoGlpi<>(Fixtures.json("ficha.json"), true, LIDO_EM),
                2, new DadoGlpi<>(ficha2, true, LIDO_EM)));
    }

    private static JsonNode json(String texto) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(texto);
    }

    private static final class GlpiClientMensagens {
        static final String SEM_DIREITO = "O usuário do portal no GLPI não tem permissão para atualizar o computador. "
                + "Confira os direitos do perfil Portal no GLPI.";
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
