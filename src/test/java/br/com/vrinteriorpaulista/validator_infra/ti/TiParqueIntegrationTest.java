package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.enums.Perfil;
import br.com.vrinteriorpaulista.validator_infra.repository.UsuarioRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClientTestes;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiSemPermissaoDeLeituraException;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiSemPermissaoException;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.MesaRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ItemDepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TI 1.12: periféricos, cadastro manual, vínculo, patrimônio genérico, tela Patrimônio e CSV, com o GlpiClient
 * mockado devolvendo as fixtures (amostra real de periféricos e de _connections, com série e contato fictícios,
 * mais monitores, impressora, ligações e infocoms sintéticos).
 * <p>
 * Parque das fixtures: PC 1 "NOTE FINANCEIRO 01" (sem patrimônio, R$ 5.890); periféricos 1-4 são ruído do agente
 * (4 é o celular em MTP); 5 Mouse manual (R$ 89,90) e 6 headset do agente, ligados ao PC 1; 7 nobreak Baixado;
 * monitor 3 DELL ligado ao PC 1 (sem patrimônio) e 4 LG solto (R$ 799); impressora 1.
 */
@IntegrationTest
class TiParqueIntegrationTest {

    private static final Instant LIDO_EM = Instant.parse("2026-11-30T15:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ESTADOS = "[{\"id\":1,\"name\":\"Em uso\",\"completename\":\"Em uso\"},"
            + "{\"id\":9,\"name\":\"Baixado\",\"completename\":\"Baixado\"}]";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UsuarioRepository usuarioRepo;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ResponsavelRepository responsavelRepo;
    @Autowired
    private AlteracaoRepository alteracaoRepo;
    @Autowired
    private DepartamentoRepository departamentoRepo;
    @Autowired
    private ColaboradorRepository colaboradorRepo;
    @Autowired
    private ItemDepartamentoRepository itemDepartamentoRepo;
    @Autowired
    private TermoRepository termoRepo;
    @Autowired
    private MesaRepository mesaRepo;

    @MockitoBean
    private GlpiClient glpi;

    private String admin;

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
        when(glpi.computadores()).thenAnswer(i -> dado(Fixtures.computadores()));
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, dado(Fixtures.json("ficha.json"))));
        when(glpi.sistemasOperacionais()).thenAnswer(i -> dado(Fixtures.sistemasLote()));
        when(glpi.firmwares()).thenAnswer(i -> dado(Fixtures.firmwares()));
        when(glpi.estados()).thenAnswer(i -> dado(json(ESTADOS)));
        when(glpi.fornecedores()).thenAnswer(i -> dado(json("[{\"id\":3,\"name\":\"Dell Computadores\"},{\"id\":4,\"name\":\"Kabum\"}]")));
        when(glpi.itens("Peripheral")).thenAnswer(i -> dado(Fixtures.json("perifericos.json")));
        when(glpi.itens("Monitor")).thenAnswer(i -> dado(Fixtures.json("monitores.json")));
        when(glpi.itens("Printer")).thenAnswer(i -> dado(Fixtures.json("impressoras.json")));
        when(glpi.ligacoes()).thenAnswer(i -> dado(ligacoes(Fixtures.json("ligacoes.json"))));
        when(glpi.infocoms()).thenAnswer(i -> dado(Fixtures.json("infocoms.json")));
        when(glpi.tiposPeriferico()).thenAnswer(i -> dado(json("[{\"id\":2,\"name\":\"Mouse\"},{\"id\":1,\"name\":\"Headset\"}]")));
        when(glpi.ficha(1)).thenAnswer(i -> {
            var ficha = Fixtures.ficha();
            ((ObjectNode) ficha.computador()).set("_connections", Fixtures.json("conexoes.json"));
            return new DadoGlpi<>(ficha, true, LIDO_EM);
        });
        when(glpi.computadorAtual(1)).thenAnswer(i -> json("{\"id\":1,\"otherserial\":null,\"states_id\":0,\"_infocoms\":[]}"));
    }

    // ---- Perfis ----

    @ParameterizedTest
    @EnumSource(value = Perfil.class, names = {"ADMIN", "DIRETORIA"})
    void adminEDiretoriaPassam(Perfil perfil) throws Exception {
        String t = token(usuario(perfil), "senha123");
        dono("Computer", 1, "Carlos Mendes", null, null, null, Vinculo.CLT);
        for (MockHttpServletRequestBuilder req : leituras()) {
            mockMvc.perform(req.header(HttpHeaders.AUTHORIZATION, t)).andExpect(status().isOk());
        }
    }

    @ParameterizedTest
    @EnumSource(value = Perfil.class, names = {"ADMIN", "DIRETORIA"}, mode = EnumSource.Mode.EXCLUDE)
    void outrosPerfisRecebem403(Perfil perfil) throws Exception {
        String t = token(usuario(perfil), "senha123");
        List<MockHttpServletRequestBuilder> todos = new java.util.ArrayList<>(List.of(leituras()));
        todos.add(post("/api/ti/perifericos").contentType(MediaType.APPLICATION_JSON).content("{}"));
        todos.add(put("/api/ti/perifericos/5").contentType(MediaType.APPLICATION_JSON).content("{}"));
        todos.add(put("/api/ti/perifericos/5/vinculo").contentType(MediaType.APPLICATION_JSON).content("{}"));
        todos.add(put("/api/ti/itens/monitor/3/patrimonio").contentType(MediaType.APPLICATION_JSON).content("{}"));
        for (MockHttpServletRequestBuilder req : todos) {
            mockMvc.perform(req.header(HttpHeaders.AUTHORIZATION, t)).andExpect(status().isForbidden());
        }
    }

    // ---- Periféricos ----

    @Test
    void listaSemORuidoComOcultosContados() throws Exception {
        dono("Computer", 1, "Carlos Mendes", LocalDate.of(2025, 3, 2), null, null, null);

        mockMvc.perform(get("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.ocultos").value(4))
                // por tipo e nome
                .andExpect(jsonPath("$.itens[*].nome", contains("Jabra Evolve2 40", "HP LaserJet M428", "DELL P2419H",
                        "LG 24MK430H", "Mouse óptico M90", "Nobreak SMS 1200VA")))
                .andExpect(jsonPath("$.itens[0].itemtype").value("Peripheral"))
                .andExpect(jsonPath("$.itens[0].tipo").value("Headset"))
                .andExpect(jsonPath("$.itens[0].tipoOrigem").value("NOME"))
                .andExpect(jsonPath("$.itens[0].origem").value("AGENTE"))
                .andExpect(jsonPath("$.itens[0].computador.id").value(1))
                .andExpect(jsonPath("$.itens[0].computador.nome").value("NOTE FINANCEIRO 01"))
                // sem responsável próprio, vale o do computador
                .andExpect(jsonPath("$.itens[0].responsavel.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.itens[0].responsavelHerdado").value(true))
                .andExpect(jsonPath("$.itens[2].itemtype").value("Monitor"))
                .andExpect(jsonPath("$.itens[2].tipo").value("Monitor"))
                .andExpect(jsonPath("$.itens[3].computador").doesNotExist())
                .andExpect(jsonPath("$.itens[3].responsavel").doesNotExist())
                .andExpect(jsonPath("$.itens[3].aquisicao.valor").value(799.0))
                .andExpect(jsonPath("$.itens[4].tipo").value("Mouse"))
                .andExpect(jsonPath("$.itens[4].tipoOrigem").value("GLPI"))
                .andExpect(jsonPath("$.itens[4].origem").value("MANUAL"))
                .andExpect(jsonPath("$.itens[4].patrimonio").value("000201"))
                .andExpect(jsonPath("$.itens[4].aquisicao.valor").value(89.9))
                .andExpect(jsonPath("$.itens[4].aquisicao.fornecedor").value("Kabum"))
                .andExpect(jsonPath("$.itens[5].estado").value("Baixado"))
                .andExpect(jsonPath("$.itens[*].oculto", not(hasItem(true))));
    }

    @Test
    void filtrosDaLista() throws Exception {
        dono("Computer", 1, "Carlos Mendes", null, null, null, null);

        mockMvc.perform(get("/api/ti/perifericos").param("tipo", "mouse").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains(5)));
        mockMvc.perform(get("/api/ti/perifericos").param("tipo", "monitor").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens", hasSize(2)));
        // sem dono: nem responsável próprio nem computador com responsável
        mockMvc.perform(get("/api/ti/perifericos").param("semDono", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].nome", contains("HP LaserJet M428", "LG 24MK430H", "Nobreak SMS 1200VA")));
        mockMvc.perform(get("/api/ti/perifericos").param("incluirOcultos", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.total").value(10))
                .andExpect(jsonPath("$.ocultos").value(4))
                .andExpect(jsonPath("$.itens[?(@.id == 4 && @.itemtype == 'Peripheral')].oculto", contains(true)))
                .andExpect(jsonPath("$.itens[?(@.id == 1 && @.itemtype == 'Peripheral')].tipo", contains("Leitor")));
    }

    @Test
    void fichaDoComputadorComPerifericosLigados() throws Exception {
        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                // _connections real do pc2: leitor de cartão e composite device (ruído); mais um monitor
                .andExpect(jsonPath("$.perifericosOcultos").value(2))
                .andExpect(jsonPath("$.perifericos", hasSize(1)))
                .andExpect(jsonPath("$.perifericos[0].id").value(3))
                .andExpect(jsonPath("$.perifericos[0].itemtype").value("Monitor"))
                .andExpect(jsonPath("$.perifericos[0].tipo").value("Monitor"))
                .andExpect(jsonPath("$.perifericos[0].computador.id").value(1))
                .andExpect(jsonPath("$.perifericos[0].origem").value("AGENTE"));
    }

    @Test
    void fichaComConexoesVazias() throws Exception {
        // pc1 real: "_connections": []
        when(glpi.ficha(1)).thenAnswer(i -> {
            var ficha = Fixtures.ficha();
            ((ObjectNode) ficha.computador()).putArray("_connections");
            return new DadoGlpi<>(ficha, true, LIDO_EM);
        });

        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.perifericos", hasSize(0)))
                .andExpect(jsonPath("$.perifericosOcultos").value(0));
    }

    @Test
    void tiposDePeriferico() throws Exception {
        mockMvc.perform(get("/api/ti/tipos-periferico").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nome", contains("Headset", "Mouse")));
    }

    // ---- Cadastro manual ----

    @Test
    void cadastroManualCompleto() throws Exception {
        when(glpi.cadastroPorNome(eq("PeripheralType"), eq("Headset"), anyString())).thenReturn(12);
        when(glpi.cadastroPorNome(eq("Manufacturer"), eq("GN Audio"), anyString())).thenReturn(5);
        when(glpi.cadastroPorNome(eq("PeripheralModel"), eq("Evolve2 65"), anyString())).thenReturn(7);
        when(glpi.criarItem(eq("Peripheral"), any())).thenReturn(8);
        when(glpi.vincular("Peripheral", 8, 1)).thenReturn(20);
        when(glpi.fornecedorPorNome("Kabum")).thenReturn(4);
        when(glpi.itemAtual("Peripheral", 8)).thenAnswer(i ->
                json("{\"id\":8,\"name\":\"Jabra Evolve2 65\",\"otherserial\":null,\"states_id\":0,\"is_dynamic\":0,\"_infocoms\":[]}"));
        // depois de criado, o GLPI já devolve o item novo e a ligação nas listas
        ArrayNode comONovo = (ArrayNode) Fixtures.json("perifericos.json");
        ObjectNode novo = (ObjectNode) comONovo.get(4).deepCopy();
        novo.put("id", 8).put("name", "Jabra Evolve2 65").put("peripheraltypes_id", "Headset").put("manufacturers_id", "GN Audio")
                .put("peripheralmodels_id", "Evolve2 65").put("serial", "SERIE-NOVA-01").put("otherserial", "000210");
        comONovo.add(novo);
        ArrayNode ligacoes = (ArrayNode) Fixtures.json("ligacoes.json");
        ligacoes.addObject().put("id", 20).put("itemtype_asset", "Computer").put("items_id_asset", 1)
                .put("itemtype_peripheral", "Peripheral").put("items_id_peripheral", 8).put("is_dynamic", 0);
        when(glpi.itens("Peripheral")).thenAnswer(i -> dado(comONovo));
        when(glpi.ligacoes()).thenAnswer(i -> dado(ligacoes(ligacoes)));

        String corpo = """
                {"tipo": "Headset", "nome": "Jabra Evolve2 65", "fabricante": "GN Audio", "modelo": "Evolve2 65",
                 "serie": "SERIE-NOVA-01", "patrimonio": "000210", "computadorId": 1, "responsavel": "Ana Paula",
                 "aquisicao": {"dataCompra": "2026-11-20", "fornecedor": "Kabum", "valor": 1299.90, "garantiaMeses": 24}}
                """;
        mockMvc.perform(post("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(8))
                .andExpect(jsonPath("$.itemtype").value("Peripheral"))
                .andExpect(jsonPath("$.tipo").value("Headset"))
                .andExpect(jsonPath("$.origem").value("MANUAL"))
                .andExpect(jsonPath("$.computador.id").value(1))
                .andExpect(jsonPath("$.responsavel.nome").value("Ana Paula"))
                .andExpect(jsonPath("$.responsavelHerdado").value(false));

        ArgumentCaptor<Map<String, Object>> item = ArgumentCaptor.captor();
        verify(glpi).criarItem(eq("Peripheral"), item.capture());
        assertThat(item.getValue()).containsEntry("name", "Jabra Evolve2 65").containsEntry("peripheraltypes_id", 12)
                .containsEntry("manufacturers_id", 5).containsEntry("peripheralmodels_id", 7)
                .containsEntry("serial", "SERIE-NOVA-01").containsEntry("is_dynamic", 0);
        verify(glpi).vincular("Peripheral", 8, 1);
        verify(glpi).atualizarItem("Peripheral", 8, Map.of("otherserial", "000210"));
        ArgumentCaptor<Map<String, Object>> infocom = ArgumentCaptor.captor();
        verify(glpi).gravarInfocom(eq("Peripheral"), eq(8), isNull(), infocom.capture());
        assertThat(infocom.getValue()).containsEntry("buy_date", "2026-11-20").containsEntry("suppliers_id", 4)
                .containsEntry("warranty_duration", 24);
        verify(glpi, never()).atualizarComputador(anyInt(), any());

        assertThat(colaboradorDe("Peripheral", 8).getNome()).isEqualTo("Ana Paula");
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Peripheral", 8))
                .extracting(Alteracao::getCampo, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("cadastro", "Headset · Jabra Evolve2 65"),
                        tuple("computador", "NOTE FINANCEIRO 01"), tuple("patrimonio", "000210"),
                        tuple("aquisicao.dataCompra", "20/11/2026"), tuple("aquisicao.fornecedor", "Kabum"),
                        tuple("aquisicao.valor", "R$ 1.299,90"), tuple("aquisicao.garantia", "24 meses"),
                        tuple("responsavel", "Ana Paula"));
        assertThat(alteracaoRepo.findByGlpiIdOrderByEmDescIdDesc(8)).isEmpty(); // não é o computador 8
    }

    @Test
    void cadastroInvalidoNaoCriaNada() throws Exception {
        when(glpi.computadorAtual(99)).thenThrow(new EntityNotFoundException("Equipamento não encontrado no GLPI"));
        for (String corpo : new String[]{"{\"nome\": \"Mouse\"}", "{\"tipo\": \"Mouse\"}",
                "{\"tipo\": \"Mouse\", \"nome\": \"M\", \"cor\": \"preto\"}",
                "{\"tipo\": \"Mouse\", \"nome\": \"M\", \"computadorId\": \"1\"}"}) {
            mockMvc.perform(post("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tipo\": \"Mouse\", \"nome\": \"M\", \"computadorId\": 99}"))
                .andExpect(status().isNotFound());
        verify(glpi, never()).criarItem(anyString(), any());
        verify(glpi, never()).cadastroPorNome(anyString(), anyString(), anyString());
        assertThat(alteracaoRepo.count()).isZero();
    }

    @Test
    void semDireitoDeCriarVira403() throws Exception {
        when(glpi.cadastroPorNome(anyString(), anyString(), anyString())).thenReturn(1);
        doThrow(new GlpiSemPermissaoException("O usuário do portal no GLPI não tem permissão para cadastrar o periférico. "
                + "Confira os direitos do perfil Portal no GLPI.")).when(glpi).criarItem(eq("Peripheral"), any());

        mockMvc.perform(post("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tipo\": \"Mouse\", \"nome\": \"Mouse USB\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensagem", startsWith("O usuário do portal no GLPI não tem permissão para cadastrar")));
        assertThat(alteracaoRepo.count()).isZero();
    }

    @Test
    void editaOCadastroDoPeriferico() throws Exception {
        when(glpi.itemAtual("Peripheral", 5)).thenAnswer(i -> json("{\"id\":5,\"name\":\"Mouse óptico M90\",\"serial\":\"SERIE-PER-005\","
                + "\"peripheraltypes_id\":2,\"manufacturers_id\":3,\"otherserial\":\"000201\",\"states_id\":1,\"is_dynamic\":0,\"_infocoms\":[]}"));
        when(glpi.cadastroPorNome("Manufacturer", "Microsoft", "o fabricante")).thenReturn(9);

        mockMvc.perform(put("/api/ti/perifericos/5").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\": \"Mouse óptico M90\", \"fabricante\": \"Microsoft\", \"serie\": null}"))
                .andExpect(status().isOk());

        verify(glpi).atualizarItem("Peripheral", 5, Map.of("manufacturers_id", 9, "serial", ""));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Peripheral", 5))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("fabricante", "Logitech", "Microsoft"), tuple("serie", "SERIE-PER-005", null));
    }

    // ---- Vínculo ----

    @Test
    void trocaEDesvinculaOComputador() throws Exception {
        ArrayNode dois = (ArrayNode) Fixtures.computadores();
        ObjectNode pc2 = (ObjectNode) dois.get(0).deepCopy();
        pc2.put("id", 2).put("name", "PC TESTE 02");
        dois.add(pc2);
        when(glpi.computadores()).thenAnswer(i -> dado(dois));
        when(glpi.computadorAtual(2)).thenAnswer(i -> json("{\"id\":2}"));
        when(glpi.itemAtual("Peripheral", 5)).thenAnswer(i -> json("{\"id\":5,\"name\":\"Mouse óptico M90\",\"is_dynamic\":0}"));
        when(glpi.ligacoesDoItem("Peripheral", 5)).thenAnswer(i -> List.of(json(
                "{\"id\":6,\"itemtype_asset\":\"Computer\",\"items_id_asset\":1,\"itemtype_peripheral\":\"Peripheral\",\"items_id_peripheral\":5}")));

        mockMvc.perform(put("/api/ti/perifericos/5/vinculo").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"computadorId\": 2}"))
                .andExpect(status().isOk());
        verify(glpi).moverVinculo(6, 2);
        verify(glpi, never()).vincular(anyString(), anyInt(), anyInt());

        // agora no PC 2: desvincular apaga só a ligação
        when(glpi.ligacoesDoItem("Peripheral", 5)).thenAnswer(i -> List.of(json(
                "{\"id\":6,\"itemtype_asset\":\"Computer\",\"items_id_asset\":2,\"itemtype_peripheral\":\"Peripheral\",\"items_id_peripheral\":5}")));
        mockMvc.perform(put("/api/ti/perifericos/5/vinculo").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"computadorId\": null}"))
                .andExpect(status().isOk());
        verify(glpi).desvincular(6);

        // mesmo computador: nada muda
        mockMvc.perform(put("/api/ti/perifericos/5/vinculo").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"computadorId\": 2}"))
                .andExpect(status().isOk());
        verify(glpi, never()).moverVinculo(6, 1);

        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Peripheral", 5))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("computador", "NOTE FINANCEIRO 01", "PC TESTE 02"),
                        tuple("computador", "PC TESTE 02", null));
    }

    @Test
    void vinculoSoltoCriaALigacaoEMonitorUsaOItemtype() throws Exception {
        when(glpi.itemAtual("Monitor", 4)).thenAnswer(i -> json("{\"id\":4,\"name\":\"LG 24MK430H\",\"is_dynamic\":0}"));
        when(glpi.ligacoesDoItem("Monitor", 4)).thenReturn(List.of());

        mockMvc.perform(put("/api/ti/perifericos/4/vinculo").param("itemtype", "Monitor").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"computadorId\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemtype").value("Monitor"));
        verify(glpi).vincular("Monitor", 4, 1);

        mockMvc.perform(put("/api/ti/perifericos/4/vinculo").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/ti/perifericos/4/vinculo").param("itemtype", "Computer").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"computadorId\": 1}"))
                .andExpect(status().isBadRequest());
    }

    // ---- Patrimônio genérico ----

    @Test
    void patrimonioDeUmMonitor() throws Exception {
        when(glpi.itemAtual("Monitor", 3)).thenAnswer(i ->
                json("{\"id\":3,\"name\":\"DELL P2419H\",\"otherserial\":null,\"states_id\":0,\"is_dynamic\":1,\"_infocoms\":[]}"));

        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\": \"000151\", \"responsavel\": \"Ana Paula\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemtype").value("Monitor"))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.responsavel.nome").value("Ana Paula"));

        verify(glpi).atualizarItem("Monitor", 3, Map.of("otherserial", "000151"));
        verify(glpi, never()).atualizarComputador(anyInt(), any());
        verify(glpi).invalidarItem("Monitor", 3);
        assertThat(responsavelRepo.findById(new ResponsavelId("Monitor", 3))).isPresent();
        assertThat(responsavelRepo.findById(ResponsavelId.computador(3))).isEmpty();

        mockMvc.perform(get("/api/ti/itens/monitor/3/alteracoes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$[*].campo", org.hamcrest.Matchers.containsInAnyOrder("patrimonio", "responsavel")));
        mockMvc.perform(get("/api/ti/equipamentos/3/alteracoes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$", hasSize(0))); // o computador 3 não é o monitor 3
    }

    @Test
    void darBaixaEhMudarOEstado() throws Exception {
        when(glpi.itemAtual("Peripheral", 5)).thenAnswer(i ->
                json("{\"id\":5,\"name\":\"Mouse óptico M90\",\"otherserial\":\"000201\",\"states_id\":1,\"is_dynamic\":0,\"_infocoms\":[]}"));

        mockMvc.perform(put("/api/ti/itens/periferico/5/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estadoId\": 9}"))
                .andExpect(status().isOk());

        verify(glpi).atualizarItem("Peripheral", 5, Map.of("states_id", 9));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Peripheral", 5))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactly(tuple("estado", "Em uso", "Baixado"));
    }

    @Test
    void celularEmMtpNuncaViraPatrimonio() throws Exception {
        when(glpi.itemAtual("Peripheral", 4)).thenAnswer(i -> json(
                "{\"id\":4,\"name\":\"Galaxy series, misc. (MTP mode)\",\"otherserial\":null,\"states_id\":0,\"is_dynamic\":1,\"_infocoms\":[]}"));

        mockMvc.perform(put("/api/ti/itens/periferico/4/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\": \"000300\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("MTP")));
        verify(glpi, never()).atualizarItem(anyString(), anyInt(), any());
    }

    @Test
    void tipoDeItemDesconhecido() throws Exception {
        mockMvc.perform(put("/api/ti/itens/cadeira/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("computador, monitor, periferico ou impressora")));
    }

    @Test
    void estadosPorTipoDeItem() throws Exception {
        when(glpi.estados()).thenAnswer(i -> dado(json("[{\"id\":1,\"name\":\"Em uso\",\"is_visible_computer\":1,\"is_visible_peripheral\":1},"
                + "{\"id\":5,\"name\":\"Em rede\",\"is_visible_computer\":1,\"is_visible_peripheral\":0}]")));

        mockMvc.perform(get("/api/ti/estados").param("tipo", "periferico").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$[*].nome", contains("Em uso")));
        mockMvc.perform(get("/api/ti/estados").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    // ---- Tela Patrimônio ----

    @Test
    void patrimonioComTotais() throws Exception {
        mockMvc.perform(get("/api/ti/patrimonio").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                // sem o ruído (1-4), sem o nobreak baixado
                .andExpect(jsonPath("$.itens[*].nome", contains("NOTE FINANCEIRO 01", "DELL P2419H", "LG 24MK430H",
                        "Jabra Evolve2 40", "Mouse óptico M90", "HP LaserJet M428")))
                .andExpect(jsonPath("$.itens[0].itemtype").value("Computer"))
                .andExpect(jsonPath("$.itens[0].tipo").value("Notebook"))
                .andExpect(jsonPath("$.itens[0].valor").value(5890.0))
                .andExpect(jsonPath("$.itens[0].dataCompra").value("2023-03-15"))
                .andExpect(jsonPath("$.itens[0].notaFiscal").value("18.442"))
                .andExpect(jsonPath("$.itens[0].garantiaAte").value("2026-03-15"))
                .andExpect(jsonPath("$.totais.quantidade").value(6))
                .andExpect(jsonPath("$.totais.valor").value(6778.9))
                .andExpect(jsonPath("$.totais.porTipo.computador.quantidade").value(1))
                .andExpect(jsonPath("$.totais.porTipo.computador.valor").value(5890.0))
                .andExpect(jsonPath("$.totais.porTipo.monitor.quantidade").value(2))
                .andExpect(jsonPath("$.totais.porTipo.monitor.valor").value(799.0))
                .andExpect(jsonPath("$.totais.porTipo.periferico.quantidade").value(2))
                .andExpect(jsonPath("$.totais.porTipo.periferico.valor").value(89.9))
                .andExpect(jsonPath("$.totais.porTipo.impressora.quantidade").value(1))
                .andExpect(jsonPath("$.totais.porTipo.impressora.valor").value(0));
    }

    @Test
    void filtrosDoPatrimonio() throws Exception {
        dono("Computer", 1, "Carlos Mendes", null, null, null, null);
        long sala = criarDepartamento("{\"nome\":\"Financeiro\",\"x\":0,\"y\":0,\"largura\":50,\"altura\":50,\"cor\":\"#3366FF\"}");
        Colaborador carlos = colaboradorDe("Computer", 1);
        carlos.setDepartamentoId(sala);
        colaboradorRepo.save(carlos);

        mockMvc.perform(get("/api/ti/patrimonio").param("tipo", "monitor").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.totais.quantidade").value(2));
        mockMvc.perform(get("/api/ti/patrimonio").param("tipo", "Mouse").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains(5)));
        mockMvc.perform(get("/api/ti/patrimonio").param("semPatrimonio", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].nome", contains("NOTE FINANCEIRO 01", "DELL P2419H", "Jabra Evolve2 40")));
        // periférico ligado herda o responsável e a sala do PC
        mockMvc.perform(get("/api/ti/patrimonio").param("responsavel", "carlos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].nome", contains("NOTE FINANCEIRO 01", "DELL P2419H", "Jabra Evolve2 40",
                        "Mouse óptico M90")))
                .andExpect(jsonPath("$.itens[1].responsavelHerdado").value(true));
        // periférico ligado segue o departamento do PC
        mockMvc.perform(get("/api/ti/patrimonio").param("departamento", "financeiro").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.totais.quantidade").value(4))
                .andExpect(jsonPath("$.itens[3].departamento.nome").value("Financeiro"))
                .andExpect(jsonPath("$.itens[3].departamento.origem").value("COLABORADOR"))
                .andExpect(jsonPath("$.itens[3].sala.nome").value("Financeiro"));
        mockMvc.perform(get("/api/ti/patrimonio").param("sala", String.valueOf(sala)).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.totais.quantidade").value(4));
        mockMvc.perform(get("/api/ti/patrimonio").param("departamento", "sem").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].nome", not(hasItem("NOTE FINANCEIRO 01"))));
        // periférico ligado: o departamento vem do computador
        mockMvc.perform(put("/api/ti/itens/periferico/6/departamento").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"departamentoId\": " + sala + "}"))
                .andExpect(status().isConflict());
    }

    @Test
    void csvParaOExcel() throws Exception {
        byte[] csv = mockMvc.perform(get("/api/ti/patrimonio.csv").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("charset=UTF-8")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"patrimonio.csv\""))
                .andReturn().getResponse().getContentAsByteArray();

        // BOM do UTF-8 para o Excel reconhecer os acentos
        assertThat(csv).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        String texto = new String(csv, StandardCharsets.UTF_8).substring(1);
        List<String> linhas = List.of(texto.split("\r\n"));
        assertThat(linhas).hasSize(7);
        assertThat(linhas.get(0)).isEqualTo("Item;ID;Nome;Tipo;Patrimônio;Responsável;Documento do responsável;Vínculo;Departamento;Origem do departamento;"
                + "Estado;Valor;Data de compra;"
                + "Nota fiscal;Garantia até");
        assertThat(linhas.get(1)).isEqualTo("computador;1;NOTE FINANCEIRO 01;Notebook;;;;;Sem departamento;;;5890,00;15/03/2023;18.442;15/03/2026");
        assertThat(linhas).anySatisfy(l -> assertThat(l).startsWith("periferico;5;Mouse óptico M90;Mouse;000201;;;;Sem departamento;;Em uso;89,90;10/01/2025;NF 2211;"));
    }

    @Test
    void celulaDoCsvSemFormulaEComSeparadorEntreAspas() {
        assertThat(br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueServiceTestes.celula("=HYPERLINK(\"x\")"))
                .isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueServiceTestes.celula("Sala; 2")).isEqualTo("\"Sala; 2\"");
        assertThat(br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueServiceTestes.celula("-10,50")).isEqualTo("-10,50");
    }

    // ---- Alertas e resumo ----

    @Test
    void semPatrimonioSoEmComputadorEMonitor() throws Exception {
        mockMvc.perform(get("/api/ti/alertas").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'SEM_PATRIMONIO')].total", contains(2)))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'SEM_PATRIMONIO')].itens[*].itemtype",
                        org.hamcrest.Matchers.containsInAnyOrder("Computer", "Monitor")))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'SEM_PATRIMONIO')].itens[?(@.itemtype == 'Monitor')].equipamento",
                        contains("DELL P2419H")));
    }

    @Test
    void resumoComPerifericos() throws Exception {
        mockMvc.perform(get("/api/ti/resumo").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                // 2 monitores, mouse, headset e impressora; sem ruído e sem o nobreak baixado
                .andExpect(jsonPath("$.perifericos").value(5))
                .andExpect(jsonPath("$.valorPerifericos").value(888.9));
    }

    // ---- Monitores (1.13) ----

    /** A tela BOE do notebook (série 0) e um monitor externo SKG com a série zerada, os dois ligados ao PC 1. */
    private void comTelaDoNotebookEMonitorSemSerie(String serieDoSkg) {
        ArrayNode monitores = (ArrayNode) Fixtures.json("monitores.json");
        ObjectNode tela = (ObjectNode) monitores.get(0).deepCopy();
        tela.put("id", 9).put("name", "BOE 0x0BCA").put("manufacturers_id", "BOE").put("monitormodels_id", "0x0BCA")
                .put("serial", "0").put("is_dynamic", 1);
        ObjectNode skg = (ObjectNode) monitores.get(0).deepCopy();
        skg.put("id", 10).put("name", "SKG MK241Y").put("manufacturers_id", "SKG").put("monitormodels_id", "MK241Y")
                .put("serial", serieDoSkg).put("is_dynamic", 1);
        monitores.add(tela);
        monitores.add(skg);
        ArrayNode ligacoes = (ArrayNode) Fixtures.json("ligacoes.json");
        for (int[] l : new int[][]{{7, 9}, {8, 10}}) {
            ligacoes.addObject().put("id", l[0]).put("itemtype_asset", "Computer").put("items_id_asset", 1)
                    .put("itemtype_peripheral", "Monitor").put("items_id_peripheral", l[1]).put("is_dynamic", 1);
        }
        when(glpi.itens("Monitor")).thenAnswer(i -> dado(monitores));
        when(glpi.ligacoes()).thenAnswer(i -> dado(ligacoes(ligacoes)));
    }

    @Test
    void telaDoNotebookFicaOcultaENaoContaComoBem() throws Exception {
        comTelaDoNotebookEMonitorSemSerie("00000000");

        mockMvc.perform(get("/api/ti/perifericos").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.ocultos").value(5))
                .andExpect(jsonPath("$.itens[?(@.itemtype == 'Monitor')].nome",
                        org.hamcrest.Matchers.containsInAnyOrder("DELL P2419H", "LG 24MK430H", "SKG MK241Y")));
        mockMvc.perform(get("/api/ti/perifericos").param("incluirOcultos", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[?(@.itemtype == 'Monitor' && @.id == 9)].motivoOculto", contains("tela do notebook")))
                .andExpect(jsonPath("$.itens[?(@.itemtype == 'Monitor' && @.id == 9)].computador.nome",
                        contains("NOTE FINANCEIRO 01")))
                .andExpect(jsonPath("$.itens[?(@.itemtype == 'Peripheral' && @.id == 2)].motivoOculto", contains("ruído do agente")));
        // não é bem: fora do Patrimônio, dos totais e do resumo
        mockMvc.perform(get("/api/ti/patrimonio").param("tipo", "monitor").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.totais.quantidade").value(3))
                .andExpect(jsonPath("$.itens[*].nome", not(hasItem("BOE 0x0BCA"))));
        mockMvc.perform(get("/api/ti/resumo").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.perifericos").value(6));
        // nem nos alertas (a tela tem série zerada, mas não é monitor sem série)
        mockMvc.perform(get("/api/ti/alertas").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.grupos[*].itens[?(@.itemtype == 'Monitor' && @.equipamentoId == 9)]", hasSize(0)));
    }

    @Test
    void telaDoNotebookNaFichaVaiParaOsOcultos() throws Exception {
        ObjectNode conexoes = (ObjectNode) Fixtures.json("conexoes.json");
        ObjectNode tela = (ObjectNode) conexoes.path("Monitor").get(0).deepCopy();
        tela.put("id", 9).put("name", "BOE 0x0BCA").put("manufacturers_id", "BOE").put("serial", "0");
        ((ArrayNode) conexoes.path("Monitor")).add(tela);
        when(glpi.ficha(1)).thenAnswer(i -> {
            var ficha = Fixtures.ficha();
            ((ObjectNode) ficha.computador()).set("_connections", conexoes);
            return new DadoGlpi<>(ficha, true, LIDO_EM);
        });

        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.perifericosOcultos").value(3))
                .andExpect(jsonPath("$.perifericos[*].nome", contains("DELL P2419H")));
    }

    @Test
    void monitorExternoComSerieZeradaGeraAlertaAteASeriePreenchida() throws Exception {
        comTelaDoNotebookEMonitorSemSerie("00000000");

        mockMvc.perform(get("/api/ti/perifericos").param("tipo", "monitor").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[?(@.id == 10)].serieNaoInformada", contains(true)))
                .andExpect(jsonPath("$.itens[?(@.id == 3)].serieNaoInformada", contains(false)));
        mockMvc.perform(get("/api/ti/alertas").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')].nivel", contains("ATENCAO")))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')].total", contains(1)))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')].itens[0].equipamentoId", contains(10)))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')].itens[0].itemtype", contains("Monitor")))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')].itens[0].mensagem",
                        contains("Monitor sem número de série: confira a etiqueta")));

        // a série preenchida pelo editor vai para o GLPI...
        when(glpi.itemAtual("Monitor", 10)).thenAnswer(i -> json("{\"id\":10,\"name\":\"SKG MK241Y\",\"serial\":\"00000000\","
                + "\"is_dynamic\":1,\"_infocoms\":[]}"));
        mockMvc.perform(put("/api/ti/perifericos/10").param("itemtype", "Monitor").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"serie\": \"SKG24A0001\"}"))
                .andExpect(status().isOk());
        verify(glpi).atualizarItem("Monitor", 10, Map.of("serial", "SKG24A0001"));
        // ...e, relida, o alerta some
        comTelaDoNotebookEMonitorSemSerie("SKG24A0001");
        mockMvc.perform(get("/api/ti/alertas").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.grupos[?(@.tipo == 'MONITOR_SEM_SERIE')]", hasSize(0)));
    }

    // ---- Etiquetas e termo (1.13) ----

    @Test
    void etiquetasDosItensPedidos() throws Exception {
        byte[] pdf = mockMvc.perform(get("/api/ti/etiquetas.pdf").param("itens", "computador:1, periferico:5,monitor:3")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"etiquetas.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        String texto = textoDoPdf(pdf);
        assertThat(texto).contains("SEM PATRIMÔNIO", "NOTE FINANCEIRO", "Notebook", "000201", "Mouse óptico M90",
                "DELL P2419H", "S/N MON-TESTE-001", "VR Interior Paulista");
    }

    @Test
    void etiquetasDeTodosComFiltro() throws Exception {
        byte[] pdf = mockMvc.perform(get("/api/ti/etiquetas.pdf").param("todos", "true").param("tipo", "monitor")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(textoDoPdf(pdf)).contains("DELL P2419H", "LG 24MK430H", "000150").doesNotContain("NOTE FINANCEIRO 01");
    }

    @Test
    void etiquetasComPedidoErrado() throws Exception {
        for (String itens : new String[]{"", "computador", "computador:x", "cadeira:1"}) {
            mockMvc.perform(get("/api/ti/etiquetas.pdf").param("itens", itens).header(HttpHeaders.AUTHORIZATION, admin))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/ti/etiquetas.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("todos=true")));
        mockMvc.perform(get("/api/ti/etiquetas.pdf").param("itens", "periferico:99").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/ti/etiquetas.pdf").param("todos", "true").param("departamento", "Departamento que não existe")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void termoSemResponsavelResponde400() throws Exception {
        mockMvc.perform(get("/api/ti/itens/computador/1/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Defina o responsável antes de gerar o termo"));
        assertThat(alteracaoRepo.count()).isZero();
    }

    @Test
    void termoSemVinculoResponde400() throws Exception {
        dono("Computer", 1, "Carlos Mendes", null, null, "12345678909", null);

        mockMvc.perform(get("/api/ti/itens/computador/1/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("Defina o vínculo do responsável (CLT, PJ…) antes de gerar o termo"));
        assertThat(alteracaoRepo.count()).isZero();
    }

    // ---- Documento e vínculo do responsável (1.13.1) ----

    @Test
    void documentoEVinculoDoResponsavelMascaradosNaRespostaENaAuditoria() throws Exception {
        when(glpi.itemAtual("Monitor", 3)).thenAnswer(i ->
                json("{\"id\":3,\"name\":\"DELL P2419H\",\"otherserial\":null,\"states_id\":0,\"is_dynamic\":1,\"_infocoms\":[]}"));

        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": \"Ana Paula\", "
                                + "\"responsavelDocumento\": \"123.456.789-09\", \"responsavelVinculo\": \"CLT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.nome").value("Ana Paula"))
                .andExpect(jsonPath("$.responsavel.documento").value("***.456.789-**"))
                .andExpect(jsonPath("$.responsavel.documentoTipo").value("CPF"))
                .andExpect(jsonPath("$.responsavel.vinculo").value("CLT"))
                .andExpect(content().string(not(containsString("12345678909"))))
                .andExpect(content().string(not(containsString("123.456.789-09"))));

        Colaborador ana = colaboradorDe("Monitor", 3);
        assertThat(ana.getDocumento()).isEqualTo("12345678909"); // só dígitos no banco
        assertThat(ana.getVinculo()).isEqualTo(Vinculo.CLT);
        int anaId = Math.toIntExact(ana.getId());
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Monitor", 3))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactly(tuple("responsavel", null, "Ana Paula"));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", anaId))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("cadastro", null, "Ana Paula (pelo editor de patrimônio)"),
                        tuple("documento", null, "***.456.789-**"), tuple("vinculo", null, "CLT"));

        // ausente não muda; troca por um CNPJ e PJ
        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavelObservacao\": \"Com cabo HDMI\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.documento").value("***.456.789-**"))
                .andExpect(jsonPath("$.responsavel.vinculo").value("CLT"));
        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responsavelDocumento\": \"12345678000195\", \"responsavelVinculo\": \"pj\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.documento").value("**.345.678/0001-**"))
                .andExpect(jsonPath("$.responsavel.documentoTipo").value("CNPJ"))
                .andExpect(jsonPath("$.responsavel.vinculo").value("PJ"));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", anaId))
                .filteredOn(a -> a.getCampo().equals("documento"))
                .extracting(Alteracao::getDe, Alteracao::getPara)
                .contains(tuple("***.456.789-**", "**.345.678/0001-**"));
        mockMvc.perform(get("/api/ti/itens/monitor/3/alteracoes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(content().string(not(containsString("12345678000195"))));

        // na lista, no CSV e no patrimônio, mascarado
        mockMvc.perform(get("/api/ti/patrimonio").param("tipo", "monitor").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[?(@.id == 3)].responsavel.documento").value(hasItem("**.345.678/0001-**")))
                .andExpect(jsonPath("$.itens[?(@.id == 3)].responsavel.documentoTipo").value(hasItem("CNPJ")));
        String csv = mockMvc.perform(get("/api/ti/patrimonio.csv").header(HttpHeaders.AUTHORIZATION, admin))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("monitor;3;DELL P2419H;Monitor;;Ana Paula;**.345.678/0001-**;PJ;")
                .doesNotContain("12345678000195");

        // null apaga
        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responsavelDocumento\": null, \"responsavelVinculo\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.nome").value("Ana Paula"))
                .andExpect(jsonPath("$.responsavel.documento").doesNotExist())
                .andExpect(jsonPath("$.responsavel.documentoTipo").doesNotExist())
                .andExpect(jsonPath("$.responsavel.vinculo").doesNotExist());
        assertThat(colaboradorRepo.findById(ana.getId()).orElseThrow())
                .extracting(Colaborador::getDocumento, Colaborador::getVinculo).containsExactly(null, null);
    }

    @Test
    void cpfOuCnpjInvalidoEVinculoDesconhecidoSao400SemGravarNada() throws Exception {
        when(glpi.itemAtual("Monitor", 3)).thenAnswer(i ->
                json("{\"id\":3,\"name\":\"DELL P2419H\",\"otherserial\":null,\"states_id\":0,\"is_dynamic\":1,\"_infocoms\":[]}"));

        for (String documento : new String[]{"123.456.789-00", "12.345.678/0001-90", "111.111.111-11", "1234"}) {
            mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\": \"000151\", \"responsavel\": "
                                    + "\"Ana Paula\", \"responsavelDocumento\": \"" + documento + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.mensagem", startsWith("responsavelDocumento inválido")));
        }
        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responsavel\": \"Ana Paula\", \"responsavelVinculo\": \"SOCIO\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem").value("responsavelVinculo deve ser CLT, PJ, ESTAGIO ou OUTRO"));
        // documento sem responsável
        mockMvc.perform(put("/api/ti/itens/monitor/3/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavelDocumento\": \"123.456.789-09\"}"))
                .andExpect(status().isBadRequest());

        verify(glpi, never()).atualizarItem(anyString(), anyInt(), any());
        assertThat(responsavelRepo.count()).isZero();
        assertThat(colaboradorRepo.count()).isZero();
        assertThat(alteracaoRepo.count()).isZero();
    }

    @Test
    void aliasDoComputadorAceitaDocumentoEVinculo() throws Exception {
        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": \"Carlos Mendes\", "
                                + "\"responsavelDocumento\": \"12345678909\", \"responsavelVinculo\": \"ESTAGIO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.documento").value("***.456.789-**"))
                .andExpect(jsonPath("$.responsavel.vinculo").value("ESTAGIO"));
        mockMvc.perform(get("/api/ti/equipamentos/1").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.responsavel.documentoTipo").value("CPF"));
    }

    // ---- Notebook coletado na dock (1.13.1) ----

    @Test
    void computadorComTipoDaDockViraNotebookComOTipoOriginal() throws Exception {
        when(glpi.computadores()).thenAnswer(i -> {
            ArrayNode pcs = (ArrayNode) Fixtures.computadores().deepCopy();
            ((ObjectNode) pcs.get(0)).put("computertypes_id", "Docking Station");
            return dado(pcs);
        });

        mockMvc.perform(get("/api/ti/patrimonio").param("tipo", "Notebook").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].nome").value("NOTE FINANCEIRO 01"))
                .andExpect(jsonPath("$.itens[0].tipo").value("Notebook"))
                .andExpect(jsonPath("$.itens[0].tipoOriginal").value("Docking Station"));
        mockMvc.perform(get("/api/ti/patrimonio").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].tipo").value("Notebook"))
                .andExpect(jsonPath("$.itens[1].nome").value("DELL P2419H"))
                .andExpect(jsonPath("$.itens[1].tipoOriginal").doesNotExist());
    }

    // ---- GLPI sem direito de leitura (1.13.1) ----

    @Test
    void leituraSemDireitoNoGlpiResponde403ComOQueFaltou() throws Exception {
        when(glpi.estados()).thenThrow(new GlpiSemPermissaoDeLeituraException("os estados", null));
        when(glpi.tiposPeriferico()).thenThrow(new GlpiSemPermissaoDeLeituraException("os tipos de periférico", null));

        mockMvc.perform(get("/api/ti/estados").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensagem").value("O usuário do portal no GLPI não tem permissão para ler os estados. "
                        + "Confira o perfil Portal no GLPI"));
        mockMvc.perform(get("/api/ti/tipos-periferico").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensagem").value("O usuário do portal no GLPI não tem permissão para ler os tipos de "
                        + "periférico. Confira o perfil Portal no GLPI"));
    }

    @Test
    void termoDoComputadorComOsPerifericosLigados() throws Exception {
        dono("Computer", 1, "Carlos Mendes", LocalDate.of(2025, 3, 2), null, "12345678909", Vinculo.CLT);

        byte[] pdf = mockMvc.perform(get("/api/ti/itens/computador/1/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"termo-computador-1.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        String texto = textoDoPdf(pdf);
        assertThat(texto).contains("Termo de Responsabilidade de Equipamento", "Carlos Mendes", "NOTE FINANCEIRO 01",
                "Notebook", "R$ 5.890,00",
                // ligados ao PC 1 e visíveis: monitor DELL, headset e mouse
                "DELL P2419H", "Jabra Evolve2 40", "Mouse óptico M90", "000201", "R$ 89,90", "Valor total: R$ 5.979,90",
                "Empresa: VR UNIDADE INTERIOR PAULISTA LTDA - ME · CNPJ 52.037.724/0001-03",
                "Eu, Carlos Mendes, inscrito(a) no CPF sob o nº 123.456.789-09, declaro que recebi da VR UNIDADE",
                "regime CLT", "Limeira, ", "R. Presidente Prudente, 389", "www.vrsoft.com.br")
                // o ruído (leitor, composite, celular) e o que não está ligado ao PC ficam de fora
                .doesNotContain("USB Composite", "multicard", "MTP", "LG 24MK430H", "Nobreak", "HP LaserJet");
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Computer", 1))
                .singleElement().satisfies(a -> {
                    assertThat(a.getCampo()).isEqualTo("termo");
                    assertThat(a.getPara()).isEqualTo("termo gerado por Administrador");
                    assertThat(a.getUsuario()).isEqualTo("admin");
                });
        mockMvc.perform(get("/api/ti/itens/computador/1/alteracoes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$[0].campo").value("termo"));
    }

    @Test
    void termoDeUmMonitorSemPerifericos() throws Exception {
        dono("Monitor", 4, "Consultoria Silva", null, null, "12345678000195", Vinculo.PJ);

        byte[] pdf = mockMvc.perform(get("/api/ti/itens/monitor/4/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(textoDoPdf(pdf)).contains("Consultoria Silva", "inscrito(a) no CNPJ sob o nº 12.345.678/0001-95",
                        "pessoa jurídica", "LG 24MK430H", "000150", "R$ 799,00")
                .doesNotContain("NOTE FINANCEIRO 01", "Jabra", "Mouse óptico");
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Monitor", 4))
                .extracting(Alteracao::getCampo).containsExactly("termo");
    }

    @Test
    void termoDoPerifericoComOResponsavelDoComputador() throws Exception {
        dono("Computer", 1, "Carlos Mendes", null, null, null, Vinculo.ESTAGIO);

        byte[] pdf = mockMvc.perform(get("/api/ti/itens/periferico/6/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(textoDoPdf(pdf)).contains("Carlos Mendes", "Jabra Evolve2 40")
                .contains("Eu, Carlos Mendes, declaro que recebi", "estagiário(a)")
                .doesNotContain("Mouse óptico", "inscrito(a)");
    }

    private static String textoDoPdf(byte[] pdf) throws java.io.IOException {
        assertThat(pdf).startsWith("%PDF-".getBytes(StandardCharsets.US_ASCII));
        com.lowagie.text.pdf.PdfReader leitor = new com.lowagie.text.pdf.PdfReader(pdf);
        try {
            var extrator = new com.lowagie.text.pdf.parser.PdfTextExtractor(leitor);
            StringBuilder sb = new StringBuilder();
            for (int pagina = 1; pagina <= leitor.getNumberOfPages(); pagina++) {
                sb.append(extrator.getTextFromPage(pagina)).append('\n');
            }
            return sb.toString();
        } finally {
            leitor.close();
        }
    }

    // ---- Apoio ----

    private static MockHttpServletRequestBuilder[] leituras() {
        return new MockHttpServletRequestBuilder[]{
                get("/api/ti/perifericos"),
                get("/api/ti/perifericos/5"),
                get("/api/ti/tipos-periferico"),
                get("/api/ti/patrimonio"),
                get("/api/ti/patrimonio.csv"),
                get("/api/ti/itens/monitor/3/alteracoes"),
                get("/api/ti/etiquetas.pdf").param("itens", "computador:1"),
                get("/api/ti/itens/computador/1/termo.pdf")
        };
    }

    private static DadoGlpi<JsonNode> dado(JsonNode dados) {
        return new DadoGlpi<>(dados, true, LIDO_EM);
    }

    private static JsonNode ligacoes(JsonNode brutas) {
        return GlpiClientTestes.normalizar(brutas, "Glpi\\Asset\\Asset_PeripheralAsset");
    }

    private static JsonNode json(String texto) {
        return JSON.readTree(texto);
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

    private String token(String login, String senha) throws Exception {
        String resposta = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"" + login + "\",\"senha\":\"" + senha + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(resposta, "$.token");
    }

    private String usuario(Perfil perfil) {
        String login = "tip." + perfil.name().toLowerCase();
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
