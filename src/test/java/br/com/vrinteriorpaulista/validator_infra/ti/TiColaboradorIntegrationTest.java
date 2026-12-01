package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Termo;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.DadoGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClientTestes;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ItemDepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.MesaRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoArquivoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TI 1.14: colaboradores, desligamento e termo com todos os itens, sobre o parque das fixtures (ver
 * TiParqueIntegrationTest): PC 1 com o monitor DELL 3, o headset 6 e o mouse 5 ligados; monitor LG 4 solto (R$ 799).
 */
@IntegrationTest
class TiColaboradorIntegrationTest {

    private static final Instant LIDO_EM = Instant.parse("2026-11-30T15:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ESTADOS = "[{\"id\":1,\"name\":\"Em uso\",\"completename\":\"Em uso\"},"
            + "{\"id\":2,\"name\":\"Estoque\",\"completename\":\"Estoque\"},"
            + "{\"id\":9,\"name\":\"Baixado\",\"completename\":\"Baixado\"}]";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ResponsavelRepository responsavelRepo;
    @Autowired
    private ColaboradorRepository colaboradorRepo;
    @Autowired
    private AlteracaoRepository alteracaoRepo;
    @Autowired
    private TermoRepository termoRepo;
    @Autowired
    private TermoArquivoRepository termoArquivoRepo;
    @Autowired
    private DepartamentoRepository departamentoRepo;
    @Autowired
    private ItemDepartamentoRepository itemDepartamentoRepo;
    @Autowired
    private MesaRepository mesaRepo;

    @MockitoBean
    private GlpiClient glpi;

    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = token();
        alteracaoRepo.deleteAll();
        responsavelRepo.deleteAll();
        termoArquivoRepo.deleteAll();
        termoRepo.deleteAll();
        colaboradorRepo.deleteAll();
        itemDepartamentoRepo.deleteAll();
        departamentoRepo.deleteAll();
        mesaRepo.deleteAll();
        when(glpi.computadores()).thenAnswer(i -> dado(Fixtures.computadores()));
        when(glpi.inventarios(any())).thenAnswer(i -> Map.of(1, dado(Fixtures.json("ficha.json"))));
        when(glpi.sistemasOperacionais()).thenAnswer(i -> dado(Fixtures.sistemasLote()));
        when(glpi.firmwares()).thenAnswer(i -> dado(Fixtures.firmwares()));
        when(glpi.estados()).thenAnswer(i -> dado(json(ESTADOS)));
        when(glpi.fornecedores()).thenAnswer(i -> dado(json("[]")));
        when(glpi.itens("Peripheral")).thenAnswer(i -> dado(Fixtures.json("perifericos.json")));
        when(glpi.itens("Monitor")).thenAnswer(i -> dado(Fixtures.json("monitores.json")));
        when(glpi.itens("Printer")).thenAnswer(i -> dado(Fixtures.json("impressoras.json")));
        when(glpi.ligacoes()).thenAnswer(i -> dado(GlpiClientTestes.normalizar(Fixtures.json("ligacoes.json"),
                "Glpi\\Asset\\Asset_PeripheralAsset")));
        when(glpi.infocoms()).thenAnswer(i -> dado(Fixtures.json("infocoms.json")));
        when(glpi.ficha(1)).thenAnswer(i -> {
            var ficha = Fixtures.ficha();
            ((ObjectNode) ficha.computador()).set("_connections", Fixtures.json("conexoes.json"));
            return new DadoGlpi<>(ficha, true, LIDO_EM);
        });
        when(glpi.computadorAtual(1)).thenAnswer(i -> json("{\"id\":1,\"otherserial\":null,\"states_id\":0,\"_infocoms\":[]}"));
        when(glpi.itemAtual("Monitor", 4)).thenAnswer(i ->
                json("{\"id\":4,\"name\":\"LG 24MK430H\",\"otherserial\":\"000150\",\"states_id\":1,\"_infocoms\":[]}"));
    }

    // ---- Cadastro ----

    @Test
    void cadastroComContatosEDocumentoMascaradoNaRespostaENaAuditoria() throws Exception {
        long suporte = departamento("Suporte");
        String resposta = mockMvc.perform(post("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"  Carlos   Mendes \", \"cargo\": \"Analista\", "
                                + "\"departamentoId\": " + suporte + ", \"email\": \"carlos@vr.com.br\", \"telefone\": \"(19) 3451-0000\", "
                                + "\"whatsapp\": \"(19) 99999-0000\", \"ramal\": \"214\", \"vinculo\": \"clt\", "
                                + "\"documento\": \"123.456.789-09\", \"inicio\": \"2024-02-01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.departamento.nome").value("Suporte"))
                .andExpect(jsonPath("$.vinculo").value("CLT"))
                .andExpect(jsonPath("$.documento").value("***.456.789-**"))
                .andExpect(jsonPath("$.documentoTipo").value("CPF"))
                .andExpect(jsonPath("$.ramal").value("214"))
                .andExpect(jsonPath("$.ativo").value(true))
                .andExpect(jsonPath("$.itens", hasSize(0)))
                .andExpect(jsonPath("$.valorTotal").value(0))
                .andExpect(jsonPath("$.alertas").value("OK"))
                .andExpect(content().string(not(containsString("12345678909"))))
                .andReturn().getResponse().getContentAsString();
        long id = id(resposta);
        assertThat(colaboradorRepo.findById(id).orElseThrow().getDocumento()).isEqualTo("12345678909");

        mockMvc.perform(put("/api/ti/colaboradores/" + id).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"Carlos Mendes\", \"cargo\": \"Analista\", "
                                + "\"departamentoId\": " + suporte + ", \"email\": \"carlos@vr.com.br\", \"telefone\": \"(19) 3451-1111\", "
                                + "\"whatsapp\": \"(19) 99999-0000\", \"ramal\": \"214\", \"vinculo\": \"PJ\", "
                                + "\"documento\": \"12.345.678/0001-95\", \"inicio\": \"2024-02-01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documento").value("**.345.678/0001-**"))
                .andExpect(jsonPath("$.vinculo").value("PJ"));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", Math.toIntExact(id)))
                .filteredOn(a -> !a.getCampo().equals("cadastro") && a.getDe() != null)
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("telefone", "(19) 3451-0000", "(19) 3451-1111"),
                        tuple("vinculo", "CLT", "PJ"), tuple("documento", "***.456.789-**", "**.345.678/0001-**"));
        assertThat(alteracaoRepo.findAll()).allSatisfy(a -> assertThat(a.getDe() + " " + a.getPara())
                .doesNotContain("12345678909", "12345678000195"));

        // documento, vínculo e departamento inválidos
        for (String corpo : new String[]{"{\"nome\": \"X\", \"documento\": \"123.456.789-00\"}",
                "{\"nome\": \"X\", \"vinculo\": \"SOCIO\"}", "{\"nome\": \"X\", \"departamentoId\": 999999}",
                "{\"nome\": \"\"}", "{\"nome\": \"X\", \"email\": \"sem-arroba\"}"}) {
            mockMvc.perform(post("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"X\", \"documento\": \"1234\"}"))
                .andExpect(jsonPath("$.mensagem", startsWith("documento inválido")));
        assertThat(colaboradorRepo.count()).isEqualTo(1);
        mockMvc.perform(get("/api/ti/colaboradores/999999").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void putParcialCampoAusenteNaoMudaENullApaga() throws Exception {
        long suporte = departamento("Suporte");
        long id = id(mockMvc.perform(post("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"Carlos Mendes\", \"cargo\": \"Analista\", "
                                + "\"departamentoId\": " + suporte + ", \"ramal\": \"214\", \"vinculo\": \"CLT\", "
                                + "\"documento\": \"123.456.789-09\", \"inicio\": \"2024-02-01\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());

        // editar só o cargo mantém o CPF e o resto
        mockMvc.perform(put("/api/ti/colaboradores/" + id).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cargo\": \"Coordenador\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cargo").value("Coordenador"))
                .andExpect(jsonPath("$.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.documento").value("***.456.789-**"))
                .andExpect(jsonPath("$.vinculo").value("CLT"))
                .andExpect(jsonPath("$.ramal").value("214"))
                .andExpect(jsonPath("$.departamento.nome").value("Suporte"))
                .andExpect(jsonPath("$.inicio").value("2024-02-01"))
                .andExpect(jsonPath("$.ativo").value(true));
        assertThat(colaboradorRepo.findById(id).orElseThrow().getDocumento()).isEqualTo("12345678909");
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", Math.toIntExact(id)))
                .filteredOn(a -> a.getDe() != null).extracting(Alteracao::getCampo).containsExactly("cargo");

        // null explícito apaga
        mockMvc.perform(put("/api/ti/colaboradores/" + id).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"documento\": null, \"departamentoId\": null, "
                                + "\"ramal\": null, \"inicio\": null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documento").doesNotExist())
                .andExpect(jsonPath("$.departamento").doesNotExist())
                .andExpect(jsonPath("$.ramal").doesNotExist())
                .andExpect(jsonPath("$.inicio").doesNotExist())
                .andExpect(jsonPath("$.cargo").value("Coordenador"));
        assertThat(colaboradorRepo.findById(id).orElseThrow().getDocumento()).isNull();

        // nome não pode ser apagado; tipos errados e e-mail inválido dão 400 sem mudar nada
        for (String corpo : new String[]{"{\"nome\": null}", "{\"nome\": \"  \"}", "{\"departamentoId\": \"x\"}",
                "{\"inicio\": \"01/02/2024\"}", "{\"ativo\": \"sim\"}", "{\"email\": \"sem-arroba\"}",
                "{\"documento\": \"123.456.789-00\"}", "[]"}) {
            mockMvc.perform(put("/api/ti/colaboradores/" + id).header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        assertThat(colaboradorRepo.findById(id).orElseThrow().getNome()).isEqualTo("Carlos Mendes");
    }

    // ---- Lista ----

    @Test
    void listaComItensValorTotalAlertasEFiltros() throws Exception {
        long suporte = departamento("Suporte");
        long carlos = colaborador("Carlos Mendes", "CLT", suporte);
        long ana = colaborador("Ana Paula", "PJ", null);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        mockMvc.perform(get("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fonteDisponivel").value(true))
                .andExpect(jsonPath("$.totais.pessoas").value(2))
                .andExpect(jsonPath("$.totais.comEquipamento").value(1))
                .andExpect(jsonPath("$.totais.semEquipamento").value(1))
                .andExpect(jsonPath("$.totais.valor").value(6778.90))
                .andExpect(jsonPath("$.totais.porVinculo.CLT").value(1))
                .andExpect(jsonPath("$.totais.porVinculo.PJ").value(1))
                // com departamento primeiro, depois sem
                .andExpect(jsonPath("$.itens[*].nome", contains("Carlos Mendes", "Ana Paula")))
                .andExpect(jsonPath("$.itens[0].departamento.nome").value("Suporte"))
                .andExpect(jsonPath("$.itens[0].quantidadeItens").value(5))
                .andExpect(jsonPath("$.itens[0].itens[*].nome", containsInAnyOrder("NOTE FINANCEIRO 01", "DELL P2419H",
                        "Jabra Evolve2 40", "Mouse óptico M90", "LG 24MK430H")))
                .andExpect(jsonPath("$.itens[0].itens[?(@.nome == 'DELL P2419H')].herdado").value(contains(true)))
                .andExpect(jsonPath("$.itens[0].itens[?(@.nome == 'LG 24MK430H')].herdado").value(contains(false)))
                .andExpect(jsonPath("$.itens[0].itens[?(@.nome == 'LG 24MK430H')].patrimonio").value(contains("000150")))
                .andExpect(jsonPath("$.itens[0].itens[?(@.nome == 'LG 24MK430H')].valor").value(contains(799.0)))
                .andExpect(jsonPath("$.itens[0].valorTotal").value(6778.90))
                // o pior status: o PC 1 está com o disco em 92%
                .andExpect(jsonPath("$.itens[0].alertas").value("PROBLEMA"))
                .andExpect(jsonPath("$.itens[1].alertas").value("OK"));

        mockMvc.perform(get("/api/ti/colaboradores").param("semEquipamento", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains((int) ana)));
        mockMvc.perform(get("/api/ti/colaboradores").param("vinculo", "clt").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains((int) carlos)))
                .andExpect(jsonPath("$.totais.pessoas").value(2)); // os totais não dependem do filtro de vínculo
        mockMvc.perform(get("/api/ti/colaboradores").param("departamento", "sem").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains((int) ana)));
        mockMvc.perform(get("/api/ti/colaboradores").param("departamento", String.valueOf(suporte))
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains((int) carlos)));
        mockMvc.perform(get("/api/ti/colaboradores").param("busca", "mendes").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[*].id", contains((int) carlos)));
        mockMvc.perform(get("/api/ti/colaboradores").param("vinculo", "SOCIO").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
    }

    // ---- Exclusão ----

    @Test
    void apagarComItensResponde409ESemItensApaga() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);
        long ana = colaborador("Ana Paula", null, null);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        mockMvc.perform(delete("/api/ti/colaboradores/" + carlos).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("Devolva ou transfira os 2 itens antes"));
        assertThat(colaboradorRepo.existsById(carlos)).isTrue();
        // desativar pelo PUT com itens também não: é o desligamento
        mockMvc.perform(put("/api/ti/colaboradores/" + carlos).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"Carlos Mendes\", \"vinculo\": \"CLT\", "
                                + "\"ativo\": false}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem", containsString("/desligar")));

        mockMvc.perform(delete("/api/ti/colaboradores/" + ana).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        assertThat(colaboradorRepo.existsById(ana)).isFalse();
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", Math.toIntExact(ana)))
                .extracting(Alteracao::getCampo).contains("excluido");
        mockMvc.perform(delete("/api/ti/colaboradores/" + ana).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
    }

    // ---- Desligamento ----

    @Test
    void desligarLiberaOsItensParaOEstoqueNoGlpi() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        mockMvc.perform(post("/api/ti/colaboradores/" + carlos + "/desligar").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"data\": \"2026-11-30\", \"destinoItens\": \"ESTOQUE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.colaborador.ativo").value(false))
                .andExpect(jsonPath("$.colaborador.desligadoEm").value("2026-11-30"))
                .andExpect(jsonPath("$.colaborador.itens", hasSize(0)))
                .andExpect(jsonPath("$.movimentos", hasSize(2)))
                .andExpect(jsonPath("$.movimentos[*].destino", contains("ESTOQUE", "ESTOQUE")))
                .andExpect(jsonPath("$.movimentos[?(@.itemtype == 'Monitor')].estadoAnterior").value(contains("Em uso")));

        verify(glpi).atualizarComputador(1, Map.of("states_id", 2));
        verify(glpi).atualizarItem("Monitor", 4, Map.of("states_id", 2));
        assertThat(responsavelRepo.count()).isZero();
        Colaborador c = colaboradorRepo.findById(carlos).orElseThrow();
        assertThat(c.isAtivo()).isFalse();
        assertThat(c.getDesligadoEm()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Monitor", 4))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("estado", "Em uso", "Estoque"), tuple("responsavel", "Carlos Mendes", null));
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Computer", 1))
                .extracting(Alteracao::getCampo).containsExactlyInAnyOrder("estado", "responsavel");
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Colaborador", Math.toIntExact(carlos)))
                .extracting(Alteracao::getCampo, Alteracao::getPara)
                .contains(tuple("desligado", "30/11/2026 · 2 itens liberado(s) para o estoque"));

        // desligado sai da lista; volta com incluirDesligados
        mockMvc.perform(get("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens", hasSize(0)));
        mockMvc.perform(get("/api/ti/colaboradores").param("incluirDesligados", "true").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].ativo").value(false));
        // de novo: 409
        mockMvc.perform(post("/api/ti/colaboradores/" + carlos + "/desligar").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"destinoItens\": \"ESTOQUE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensagem").value("O colaborador Carlos Mendes já foi desligado em 30/11/2026"));
    }

    @Test
    void desligarTransfereOsItensParaOutroColaborador() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);
        long ana = colaborador("Ana Paula", "PJ", null);
        long bia = colaborador("Bia Souza", null, null);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        // destino inválido: ele mesmo, desligado, inexistente, texto
        Colaborador b = colaboradorRepo.findById(bia).orElseThrow();
        b.setAtivo(false);
        colaboradorRepo.save(b);
        for (String destino : new String[]{String.valueOf(carlos), String.valueOf(bia), "999999", "\"lixo\"", "null"}) {
            mockMvc.perform(post("/api/ti/colaboradores/" + carlos + "/desligar").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"destinoItens\": " + destino + "}"))
                    .andExpect(status().isBadRequest());
        }
        assertThat(colaboradorRepo.findById(carlos).orElseThrow().isAtivo()).isTrue();

        mockMvc.perform(post("/api/ti/colaboradores/" + carlos + "/desligar").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"data\": \"2026-12-01\", \"destinoItens\": " + ana + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.movimentos[*].destino", contains("COLABORADOR", "COLABORADOR")))
                .andExpect(jsonPath("$.movimentos[*].colaboradorNome", contains("Ana Paula", "Ana Paula")));

        assertThat(responsavelRepo.findAll()).extracting(Responsavel::chave, Responsavel::getColaboradorId, Responsavel::getDesde)
                .containsExactlyInAnyOrder(tuple(ResponsavelId.computador(1), ana, LocalDate.of(2026, 12, 1)),
                        tuple(new ResponsavelId("Monitor", 4), ana, LocalDate.of(2026, 12, 1)));
        verify(glpi, never()).atualizarComputador(anyInt(), any());
        verify(glpi, never()).atualizarItem(anyString(), anyInt(), any());
        assertThat(alteracaoRepo.findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Computer", 1))
                .extracting(Alteracao::getCampo, Alteracao::getDe, Alteracao::getPara)
                .containsExactlyInAnyOrder(tuple("responsavel", "Carlos Mendes", "Ana Paula"),
                        tuple("responsavelDesde", null, "01/12/2026"));
        mockMvc.perform(get("/api/ti/colaboradores/" + ana).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.quantidadeItens").value(5));
    }

    // ---- Termo ----

    @Test
    void termoDoColaboradorComTodosOsItensEntraNoHistorico() throws Exception {
        long suporte = departamento("Suporte");
        long carlos = colaborador("Carlos Mendes", "CLT", suporte);
        Colaborador c = colaboradorRepo.findById(carlos).orElseThrow();
        c.setDocumento("12345678909");
        colaboradorRepo.save(c);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        byte[] pdf = mockMvc.perform(get("/api/ti/colaboradores/" + carlos + "/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"termo-colaborador-" + carlos + ".pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(textoDoPdf(pdf)).contains("Carlos Mendes", "Suporte", "inscrito(a) no CPF sob o nº 123.456.789-09",
                "NOTE FINANCEIRO 01", "DELL P2419H", "Jabra Evolve2 40", "Mouse óptico M90", "LG 24MK430H", "000150",
                "Valor total: R$ 6.778,90");
        // o termo de um item também entra no histórico do colaborador
        mockMvc.perform(get("/api/ti/itens/monitor/4/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());

        assertThat(termoRepo.findByColaboradorIdOrderByGeradoEmDescIdDesc(carlos)).extracting(Termo::getEscopo)
                .containsExactly(Termo.Escopo.ITEM, Termo.Escopo.COLABORADOR);
        mockMvc.perform(get("/api/ti/colaboradores/" + carlos).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.termos", hasSize(2)))
                .andExpect(jsonPath("$.termos[0].escopo").value("ITEM"))
                .andExpect(jsonPath("$.termos[0].itens[*].nome", contains("LG 24MK430H")))
                .andExpect(jsonPath("$.termos[1].escopo").value("COLABORADOR"))
                .andExpect(jsonPath("$.termos[1].geradoPor").value("admin"))
                .andExpect(jsonPath("$.termos[1].geradoPorNome").value("Administrador"))
                .andExpect(jsonPath("$.termos[1].itens", hasSize(5)))
                .andExpect(content().string(not(containsString("12345678909"))));
        // a lista não traz os termos
        mockMvc.perform(get("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.itens[0].termos").doesNotExist());
    }

    @Test
    void termoGeradoFicaArquivadoEBaixaOMesmoPdf() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);
        dono("Computer", 1, carlos);
        dono("Monitor", 4, carlos);

        byte[] doColaborador = mockMvc.perform(get("/api/ti/colaboradores/" + carlos + "/termo.pdf")
                        .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        byte[] doItem = mockMvc.perform(get("/api/ti/itens/monitor/4/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        var lista = termoRepo.findByColaboradorIdOrderByGeradoEmDescIdDesc(carlos);
        assertThat(lista).hasSize(2);
        long idItem = lista.get(0).getId();
        long idColaborador = lista.get(1).getId();
        var arquivo = termoArquivoRepo.findById(idColaborador).orElseThrow();
        assertThat(arquivo.getSha256()).isEqualTo(sha256(doColaborador));
        assertThat(arquivo.getTamanho()).isEqualTo(doColaborador.length);

        byte[] baixado = mockMvc.perform(get("/api/ti/termos/" + idColaborador + ".pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"termo-colaborador-" + carlos + ".pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(sha256(baixado)).isEqualTo(sha256(doColaborador));
        byte[] baixadoItem = mockMvc.perform(get("/api/ti/termos/" + idItem + ".pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"termo-monitor-4.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(sha256(baixadoItem)).isEqualTo(sha256(doItem));

        mockMvc.perform(get("/api/ti/colaboradores/" + carlos).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.termos[0].arquivado").value(true))
                .andExpect(jsonPath("$.termos[1].arquivado").value(true));
    }

    @Test
    void termoSemArquivoOuInexistenteResponde404() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);
        // como os termos gerados antes da 1.14.1: só o histórico, sem PDF guardado
        Termo antigo = new Termo();
        antigo.setColaboradorId(carlos);
        antigo.setColaboradorNome("Carlos Mendes");
        antigo.setEscopo(Termo.Escopo.COLABORADOR);
        antigo.setGeradoEm(Instant.parse("2026-11-20T12:00:00Z"));
        antigo.setGeradoPor("admin");
        long id = termoRepo.save(antigo).getId();

        mockMvc.perform(get("/api/ti/termos/" + id + ".pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensagem", containsString("1.14.1")));
        mockMvc.perform(get("/api/ti/termos/999999.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/ti/colaboradores/" + carlos).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.termos", hasSize(1)))
                .andExpect(jsonPath("$.termos[0].arquivado").value(false));
    }

    private static String sha256(byte[] dados) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(dados));
    }

    @Test
    void termoSemVinculoOuSemItensResponde400() throws Exception {
        long semVinculo = colaborador("Carlos Mendes", null, null);
        dono("Computer", 1, semVinculo);
        long semItens = colaborador("Ana Paula", "CLT", null);

        mockMvc.perform(get("/api/ti/colaboradores/" + semVinculo + "/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensagem", containsString("vínculo")));
        mockMvc.perform(get("/api/ti/colaboradores/" + semItens + "/termo.pdf").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
        assertThat(termoRepo.count()).isZero();
    }

    // ---- Editor de patrimônio ----

    @Test
    void patrimonioAceitaColaboradorIdEONomeDeQuemJaExiste() throws Exception {
        long carlos = colaborador("Carlos Mendes", "CLT", null);

        mockMvc.perform(put("/api/ti/itens/monitor/4/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"colaboradorId\": " + carlos + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.colaboradorId").value(carlos))
                .andExpect(jsonPath("$.responsavel.nome").value("Carlos Mendes"))
                .andExpect(jsonPath("$.responsavel.vinculo").value("CLT"));
        // pelo nome, com outra grafia: o mesmo colaborador, sem criar outro
        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": \"  carlos MENDES\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.colaboradorId").value(carlos));
        assertThat(colaboradorRepo.count()).isEqualTo(1);
        // nome novo cria o colaborador
        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"responsavel\": \"Ana Paula\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responsavel.nome").value("Ana Paula"));
        assertThat(colaboradorRepo.count()).isEqualTo(2);

        // os dois juntos, inexistente e desligado: 400
        Colaborador desligado = colaboradorRepo.findById(colaborador("Bia Souza", null, null)).orElseThrow();
        desligado.setAtivo(false);
        colaboradorRepo.save(desligado);
        for (String corpo : new String[]{"{\"colaboradorId\": " + carlos + ", \"responsavel\": \"Carlos Mendes\"}",
                "{\"colaboradorId\": 999999}", "{\"colaboradorId\": " + desligado.getId() + "}"}) {
            mockMvc.perform(put("/api/ti/itens/monitor/4/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                            .contentType(MediaType.APPLICATION_JSON).content(corpo))
                    .andExpect(status().isBadRequest());
        }
        assertThat(responsavelRepo.findById(new ResponsavelId("Monitor", 4)).orElseThrow().getColaboradorId()).isEqualTo(carlos);
    }

    // ---- Apoio ----

    private long colaborador(String nome, String vinculo, Long departamentoId) throws Exception {
        String resposta = mockMvc.perform(post("/api/ti/colaboradores").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nome\": \"" + nome + "\""
                                + (vinculo != null ? ", \"vinculo\": \"" + vinculo + "\"" : "")
                                + (departamentoId != null ? ", \"departamentoId\": " + departamentoId : "") + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return id(resposta);
    }

    private long departamento(String nome) throws Exception {
        String resposta = mockMvc.perform(post("/api/ti/departamentos").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\": \"" + nome + "\", \"x\": 0, \"y\": 0, \"largura\": 50, \"altura\": 50}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return id(resposta);
    }

    private void dono(String itemtype, int id, long colaboradorId) {
        responsavelRepo.save(new Responsavel(itemtype, id, colaboradorId, null, null, "carla.dias", Instant.now()));
    }

    private static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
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

    private static DadoGlpi<JsonNode> dado(JsonNode dados) {
        return new DadoGlpi<>(dados, true, LIDO_EM);
    }

    private static JsonNode json(String texto) {
        return JSON.readTree(texto);
    }

    private String token() throws Exception {
        String resposta = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"login\":\"admin\",\"senha\":\"admin\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(resposta, "$.token");
    }
}
