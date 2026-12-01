package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GlpiClientTest {

    private static final String BASE = "http://glpi.test/apirest.php";
    private static final String SESSAO = BASE + "/initSession";
    private static final String LISTA = BASE + "/Computer?expand_dropdowns=true&range=0-999";
    private static final String INVENTARIO = BASE + "/Computer/1?expand_dropdowns=true&with_devices=true&with_disks=true"
            + "&with_softwares=true&with_infocoms=true&with_networkports=true";
    private static final String FICHA = INVENTARIO + "&with_logs=true&with_connections=true";
    private static final String ATUAL = BASE + "/Computer/1?with_infocoms=true";
    private static final String FORNECEDORES = BASE + "/Supplier?range=0-999";
    private static final String SEM_DIREITO = "[\"ERROR_GLPI_UPDATE\",[{\"1\":false,"
            + "\"message\":\"You don't have permission to perform this action.\"}]]";
    private static final String SEM_LEITURA = "[\"ERROR_RIGHT_MISSING\",\"You don't have permission to perform this action.\"]";
    private static final String SISTEMAS = BASE + "/Computer/1/Item_OperatingSystem?expand_dropdowns=true";
    private static final String SISTEMAS_LOTE = BASE + "/Item_OperatingSystem?range=0-999&expand_dropdowns=true";
    private static final String ANTIVIRUS = BASE + "/Computer/1/ItemAntivirus?expand_dropdowns=true";
    private static final Instant INICIO = Instant.parse("2026-11-27T15:00:00Z");

    private MockRestServiceServer servidor;
    private final Relogio relogio = new Relogio(INICIO);
    private GlpiClient glpi;

    /** ordenado=false para a ficha, que faz três chamadas em paralelo. */
    private void montar(boolean ordenado) {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        servidor = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(!ordenado).build();
        glpi = new GlpiClient(builder.build(), "app-token-teste", "user-token-teste", relogio);
    }

    // ---- Sessão ----

    @Test
    void abreASessaoComOsTokensEReaproveitaOSessionToken() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO))
                .andExpect(method(GET))
                .andExpect(header("App-Token", "app-token-teste"))
                .andExpect(header("Authorization", "user_token user-token-teste"))
                .andExpect(headerDoesNotExist("Session-Token"))
                .andRespond(sessao("sessao-1"));
        servidor.expect(times(2), requestTo(LISTA))
                .andExpect(header("App-Token", "app-token-teste"))
                .andExpect(header("Session-Token", "sessao-1"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(json(Fixtures.texto("computadores.json")));

        glpi.computadores();
        relogio.avancar(Duration.ofMinutes(6));
        glpi.computadores();

        servidor.verify();
    }

    @Test
    void depoisDeUm401AbreUmaNovaSessaoERepeteAChamada() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("[\"ERROR_SESSION_TOKEN_INVALID\",\"session_token seems invalid\"]"));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(LISTA)).andExpect(header("Session-Token", "sessao-2"))
                .andRespond(json(Fixtures.texto("computadores.json")));

        DadoGlpi<JsonNode> lista = glpi.computadores();

        assertThat(lista.fonteDisponivel()).isTrue();
        assertThat(lista.dados().get(0).path("name").asString()).isEqualTo("NOTE FINANCEIRO 01");
        servidor.verify();
    }

    @Test
    void renovaASessaoUmaUnicaVez() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        // Uma terceira sessão faria o MockRestServiceServer falhar com requisição inesperada

        assertThatThrownBy(() -> glpi.computadores())
                .isInstanceOf(ServicoIndisponivelException.class)
                .hasMessage(GlpiClient.MENSAGEM_INDISPONIVEL);
        servidor.verify();
    }

    @Test
    void naoConfiguradoResponde503SemChamarOGlpi() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        servidor = MockRestServiceServer.bindTo(builder).build();
        glpi = new GlpiClient(builder.build(), "app-token-teste", " ", relogio);

        assertThat(glpi.configurado()).isFalse();
        assertThatThrownBy(() -> glpi.computadores())
                .isInstanceOf(ServicoIndisponivelException.class)
                .hasMessage("Integração com o GLPI não configurada");
        assertThatThrownBy(() -> glpi.ficha(1)).hasMessage("Integração com o GLPI não configurada");
        servidor.verify();
    }

    @Test
    void urlDaApiAceitaComESemApirest() {
        assertThat(GlpiClient.urlDaApi("http://host.docker.internal:8095")).isEqualTo("http://host.docker.internal:8095/apirest.php");
        assertThat(GlpiClient.urlDaApi("http://host.docker.internal:8095/")).isEqualTo("http://host.docker.internal:8095/apirest.php");
        assertThat(GlpiClient.urlDaApi("http://glpi/apirest.php")).isEqualTo("http://glpi/apirest.php");
    }

    // ---- Cache e fallback ----

    @Test
    void listaFicaEmCachePorCincoMinutos() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(json(Fixtures.texto("computadores.json")));

        DadoGlpi<JsonNode> primeira = glpi.computadores();
        relogio.avancar(Duration.ofMinutes(4).plusSeconds(59));
        DadoGlpi<JsonNode> segunda = glpi.computadores();

        assertThat(segunda.fonteDisponivel()).isTrue();
        assertThat(segunda.atualizadoEm()).isEqualTo(INICIO);
        assertThat(segunda.dados()).isSameAs(primeira.dados());
        servidor.verify();
    }

    @Test
    void glpiComErroDevolveOUltimoCacheSinalizado() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(json(Fixtures.texto("computadores.json")));
        servidor.expect(once(), requestTo(LISTA)).andRespond(withServerError());

        glpi.computadores();
        relogio.avancar(Duration.ofMinutes(10));
        DadoGlpi<JsonNode> lista = glpi.computadores();

        assertThat(lista.fonteDisponivel()).isFalse();
        assertThat(lista.atualizadoEm()).isEqualTo(INICIO);
        assertThat(lista.dados().size()).isEqualTo(1);
        servidor.verify();
    }

    @Test
    void glpiForaDoArSemCacheResponde503EEsperaUmMinutoParaTentarDeNovo() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(withException(new SocketTimeoutException("timeout")));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(json(Fixtures.texto("computadores.json")));

        assertThatThrownBy(() -> glpi.computadores()).isInstanceOf(ServicoIndisponivelException.class);
        relogio.avancar(Duration.ofSeconds(30));
        // Dentro da espera nem tenta: sem requisição nova
        assertThatThrownBy(() -> glpi.computadores()).isInstanceOf(ServicoIndisponivelException.class);
        relogio.avancar(Duration.ofSeconds(31));
        assertThat(glpi.computadores().fonteDisponivel()).isTrue();
        servidor.verify();
    }

    @Test
    void glpiForaDoArComCacheVencidoUsaOCache() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LISTA)).andRespond(json(Fixtures.texto("computadores.json")));
        servidor.expect(once(), requestTo(LISTA)).andRespond(withException(new IOException("Connection refused")));

        glpi.computadores();
        relogio.avancar(Duration.ofHours(2));
        DadoGlpi<JsonNode> lista = glpi.computadores();

        assertThat(lista.fonteDisponivel()).isFalse();
        assertThat(lista.atualizadoEm()).isEqualTo(INICIO);
        servidor.verify();
    }

    // ---- Ficha ----

    @Test
    void fichaJuntaAsTresChamadasNoMesmoCache() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FICHA)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(json(Fixtures.texto("ficha.json")));
        servidor.expect(once(), requestTo(SISTEMAS)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(json(Fixtures.texto("sistema-operacional.json")));
        servidor.expect(once(), requestTo(ANTIVIRUS)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(json(Fixtures.texto("antivirus.json")));

        DadoGlpi<FichaGlpi> primeira = glpi.ficha(1);
        relogio.avancar(Duration.ofMinutes(3));
        DadoGlpi<FichaGlpi> segunda = glpi.ficha(1);

        assertThat(primeira.dados().computador().path("name").asString()).isEqualTo("NOTE FINANCEIRO 01");
        assertThat(primeira.dados().sistemas().get(0).path("operatingsystems_id").asString()).isEqualTo("Microsoft Windows 11 Pro");
        assertThat(primeira.dados().antivirus().get(0).path("name").asString()).isEqualTo("Windows Defender");
        assertThat(segunda.dados()).isSameAs(primeira.dados());
        servidor.verify();
    }

    @Test
    void semPermissaoNoAntivirusTentaNumaSessaoNovaEAFichaSegueSemEle() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(FICHA)).andRespond(json(Fixtures.texto("ficha.json")));
        servidor.expect(once(), requestTo(SISTEMAS)).andRespond(json(Fixtures.texto("sistema-operacional.json")));
        servidor.expect(times(2), requestTo(ANTIVIRUS))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("[\"ERROR_RIGHT_MISSING\",\"You don't have permission to perform this action.\"]"));

        DadoGlpi<FichaGlpi> ficha = glpi.ficha(1);

        assertThat(ficha.fonteDisponivel()).isTrue();
        assertThat(ficha.dados().antivirus()).isNull();
        assertThat(ficha.dados().sistemas()).isNotNull();
        servidor.verify();
    }

    @Test
    void fichaInexistenteResponde404() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Computer/99?expand_dropdowns=true&with_devices=true&with_disks=true"
                + "&with_softwares=true&with_infocoms=true&with_networkports=true&with_logs=true&with_connections=true"))
                .andRespond(withResourceNotFound());
        servidor.expect(once(), requestTo(BASE + "/Computer/99/Item_OperatingSystem?expand_dropdowns=true")).andRespond(withResourceNotFound());
        servidor.expect(once(), requestTo(BASE + "/Computer/99/ItemAntivirus?expand_dropdowns=true")).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> glpi.ficha(99)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void inventariosEmLoteDevolvemVazioQuandoOGlpiFalhaSemCache() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(INVENTARIO)).andRespond(withServerError());

        Map<Integer, DadoGlpi<JsonNode>> inventarios = glpi.inventarios(List.of(1));

        assertThat(inventarios.get(1).dados()).isNull();
        assertThat(inventarios.get(1).fonteDisponivel()).isFalse();
        servidor.verify();
    }

    @Test
    void inventarioDaListaSoChamaOComputadorEAproveitaAFicha() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FICHA)).andRespond(json(Fixtures.texto("ficha.json")));
        servidor.expect(once(), requestTo(SISTEMAS)).andRespond(json(Fixtures.texto("sistema-operacional.json")));
        servidor.expect(once(), requestTo(ANTIVIRUS)).andRespond(json(Fixtures.texto("antivirus.json")));

        glpi.ficha(1);
        // dentro dos 5 min, a lista usa o Computer/1 que a ficha acabou de ler: nenhuma chamada a mais
        DadoGlpi<JsonNode> inventario = glpi.inventarios(List.of(1)).get(1);

        assertThat(inventario.dados().path("name").asString()).isEqualTo("NOTE FINANCEIRO 01");
        servidor.verify();
    }

    // ---- SO de todos os computadores ----

    @Test
    void sistemasEmLoteNumaChamadaComCache() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(SISTEMAS_LOTE)).andExpect(method(GET)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(json(Fixtures.texto("sistemas-lote.json")));

        DadoGlpi<JsonNode> primeira = glpi.sistemasOperacionais();
        relogio.avancar(Duration.ofMinutes(4));
        DadoGlpi<JsonNode> segunda = glpi.sistemasOperacionais();

        assertThat(primeira.dados()).hasSize(3);
        assertThat(segunda.dados()).isSameAs(primeira.dados());
        servidor.verify();
    }

    @Test
    void firmwaresSemDireitoViramListaVazia() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/DeviceFirmware?range=0-999&expand_dropdowns=true"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(BASE + "/DeviceFirmware?range=0-999&expand_dropdowns=true"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));

        DadoGlpi<JsonNode> firmwares = glpi.firmwares();

        assertThat(firmwares.fonteDisponivel()).isTrue();
        assertThat(firmwares.dados()).isEmpty();
        servidor.verify();
    }

    // ---- Leitura sem direito (1.13.1) ----

    private static final String ESTADOS = BASE + "/State?range=0-999";
    private static final String TIPOS_PERIFERICO = BASE + "/PeripheralType?range=0-999";

    @Test
    void leituraSemDireitoTentaUmaVezNumaSessaoNovaEDepoisResponde403() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(ESTADOS)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(ESTADOS)).andExpect(header("Session-Token", "sessao-2"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        // uma terceira sessão faria o MockRestServiceServer falhar com requisição inesperada

        assertThatThrownBy(() -> glpi.estados())
                .isInstanceOf(GlpiSemPermissaoDeLeituraException.class)
                .isInstanceOf(ServicoIndisponivelException.class) // as telas que juntam dados seguem sem ele
                .hasMessage("O usuário do portal no GLPI não tem permissão para ler os estados. "
                        + "Confira o perfil Portal no GLPI");
        servidor.verify();
    }

    @Test
    void direitoDadoNoGlpiValeNaSessaoNovaSemReiniciar() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        // a sessão 1 foi aberta antes de o perfil Portal ganhar o direito
        servidor.expect(once(), requestTo(TIPOS_PERIFERICO)).andExpect(header("Session-Token", "sessao-1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(TIPOS_PERIFERICO)).andExpect(header("Session-Token", "sessao-2"))
                .andRespond(json("[{\"id\":2,\"name\":\"Mouse\"}]"));
        // e a sessão nova fica para as próximas leituras
        servidor.expect(once(), requestTo(FORNECEDORES)).andExpect(header("Session-Token", "sessao-2"))
                .andRespond(json("[]"));

        DadoGlpi<JsonNode> tipos = glpi.tiposPeriferico();
        glpi.fornecedores();

        assertThat(tipos.fonteDisponivel()).isTrue();
        assertThat(tipos.dados().get(0).path("name").asString()).isEqualTo("Mouse");
        servidor.verify();
    }

    @Test
    void leituraSemDireitoNaoUsaOCacheVencidoNemEsperaUmMinuto() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FORNECEDORES)).andRespond(json("[{\"id\":3,\"name\":\"Dell\"}]"));
        servidor.expect(once(), requestTo(FORNECEDORES))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(FORNECEDORES))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(FORNECEDORES)).andRespond(json("[]"));

        glpi.fornecedores();
        relogio.avancar(Duration.ofMinutes(6));
        assertThatThrownBy(() -> glpi.fornecedores()).isInstanceOf(GlpiSemPermissaoDeLeituraException.class)
                .hasMessageContaining("ler os fornecedores");
        // não é GLPI fora do ar: a próxima leitura vai ao GLPI na hora
        assertThat(glpi.fornecedores().dados()).isEmpty();
        servidor.verify();
    }

    // ---- Periféricos (1.12) ----

    private static final String LIGACAO_11 = BASE + "/Glpi%5CAsset%5CAsset_PeripheralAsset";

    @Test
    void ligacoesEmLoteNoNomeDoGlpi11ComCache() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LIGACAO_11 + "?range=0-999")).andExpect(method(GET))
                .andRespond(json(Fixtures.texto("ligacoes.json")));

        DadoGlpi<JsonNode> ligacoes = glpi.ligacoes();
        glpi.ligacoes();

        assertThat(ligacoes.dados()).hasSize(6);
        assertThat(ligacoes.dados().get(5).path("itemtype_peripheral").asString()).isEqualTo("Peripheral");
        assertThat(ligacoes.dados().get(5).path("items_id_asset").asInt()).isEqualTo(1);
        servidor.verify();
    }

    @Test
    void semAsset_PeripheralAssetTentaOComputer_ItemDoGlpi10() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LIGACAO_11 + "?range=0-999"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("[\"ERROR_RESOURCE_NOT_FOUND_NOR_COMMONDBTM\",\"resource not found or not an instance of CommonDBTM\"]"));
        servidor.expect(once(), requestTo(BASE + "/Computer_Item?range=0-999"))
                .andRespond(json("[{\"id\":9,\"computers_id\":1,\"itemtype\":\"Monitor\",\"items_id\":3,\"is_deleted\":0,\"is_dynamic\":1}]"));
        servidor.expect(once(), requestTo(BASE + "/Computer_Item")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.computers_id").value(1))
                .andExpect(jsonPath("$.input.itemtype").value("Peripheral"))
                .andExpect(jsonPath("$.input.items_id").value(5))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{\"id\":10,\"message\":\"\"}"));

        JsonNode ligacoes = glpi.ligacoes().dados();
        // a gravação usa o nome que respondeu
        glpi.vincular("Peripheral", 5, 1);

        assertThat(ligacoes).singleElement().satisfies(l -> {
            assertThat(l.path("itemtype_asset").asString()).isEqualTo("Computer");
            assertThat(l.path("items_id_asset").asInt()).isEqualTo(1);
            assertThat(l.path("itemtype_peripheral").asString()).isEqualTo("Monitor");
            assertThat(l.path("items_id_peripheral").asInt()).isEqualTo(3);
        });
        servidor.verify();
    }

    @Test
    void vinculaTrocaEDesvinculaPelaLigacao() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(LIGACAO_11 + "?range=0-999")).andRespond(json("[]"));
        servidor.expect(once(), requestTo(LIGACAO_11)).andExpect(method(POST))
                .andExpect(jsonPath("$.input.itemtype_asset").value("Computer"))
                .andExpect(jsonPath("$.input.items_id_asset").value(1))
                .andExpect(jsonPath("$.input.itemtype_peripheral").value("Peripheral"))
                .andExpect(jsonPath("$.input.items_id_peripheral").value(8))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{\"id\":11,\"message\":\"\"}"));
        servidor.expect(once(), requestTo(LIGACAO_11 + "/11")).andExpect(method(PUT))
                .andExpect(jsonPath("$.input.id").value(11))
                .andExpect(jsonPath("$.input.items_id_asset").value(2))
                .andRespond(json("[{\"11\":true,\"message\":\"\"}]"));
        servidor.expect(once(), requestTo(LIGACAO_11 + "/11")).andExpect(method(org.springframework.http.HttpMethod.DELETE))
                .andRespond(json("[{\"11\":true,\"message\":\"\"}]"));

        assertThat(glpi.vincular("Peripheral", 8, 1)).isEqualTo(11);
        glpi.moverVinculo(11, 2);
        glpi.desvincular(11);
        servidor.verify();
    }

    @Test
    void cadastraOPerifericoComTipoNovo() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/PeripheralType?range=0-999"))
                .andRespond(json("[{\"id\":1,\"name\":\"Mouse\"}]"));
        servidor.expect(once(), requestTo(BASE + "/PeripheralType")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.name").value("Headset"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{\"id\":2,\"message\":\"\"}"));
        servidor.expect(once(), requestTo(BASE + "/Manufacturer?range=0-999"))
                .andRespond(json("[{\"id\":5,\"name\":\"GN Audio\"}]"));
        servidor.expect(once(), requestTo(BASE + "/Peripheral")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.name").value("Jabra Evolve2 65"))
                .andExpect(jsonPath("$.input.peripheraltypes_id").value(2))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{\"id\":8,\"message\":\"\"}"));

        assertThat(glpi.cadastroPorNome("PeripheralType", "Headset", "o tipo de periférico")).isEqualTo(2);
        assertThat(glpi.cadastroPorNome("Manufacturer", " gn audio ", "o fabricante")).isEqualTo(5); // sem POST
        assertThat(glpi.criarItem("Peripheral", Map.of("name", "Jabra Evolve2 65", "peripheraltypes_id", 2))).isEqualTo(8);
        servidor.verify();
    }

    @Test
    void semDireitoDeCriarPerifericoVira403() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Peripheral")).andExpect(method(POST))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(BASE + "/Peripheral")).andExpect(method(POST))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));

        assertThatThrownBy(() -> glpi.criarItem("Peripheral", Map.of("name", "X")))
                .isInstanceOf(GlpiSemPermissaoException.class)
                .hasMessage("O usuário do portal no GLPI não tem permissão para cadastrar o periférico. "
                        + "Confira os direitos do perfil Portal no GLPI.");
        servidor.verify();
    }

    @Test
    void listaDeUmTipoSemDireitoVemVazia() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Printer?expand_dropdowns=true&range=0-999"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(BASE + "/Printer?expand_dropdowns=true&range=0-999"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(BASE + "/Monitor?expand_dropdowns=true&range=0-999"))
                .andExpect(header("Session-Token", "sessao-2"))
                .andRespond(json(Fixtures.texto("monitores.json")));

        assertThat(glpi.itens("Printer").dados()).isEmpty();
        assertThat(glpi.itens("Monitor").dados()).hasSize(2);
        servidor.verify();
    }

    @Test
    void infocomDeUmPerifericoECriadaComOItemtypeDele() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Infocom")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.itemtype").value("Peripheral"))
                .andExpect(jsonPath("$.input.items_id").value(8))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("{\"id\":12,\"message\":\"\"}"));

        assertThat(glpi.gravarInfocom("Peripheral", 8, null, Map.of("value", 199))).isEqualTo(12);
        servidor.verify();
    }

    // ---- Escrita ----

    @Test
    void atualizaOComputadorComPut() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Computer/1")).andExpect(method(PUT))
                .andExpect(header("Session-Token", "sessao-1"))
                .andExpect(jsonPath("$.input.id").value(1))
                .andExpect(jsonPath("$.input.otherserial").value("000143"))
                .andExpect(jsonPath("$.input.states_id").value(2))
                .andRespond(json("[{\"1\":true,\"message\":\"\"}]"));

        glpi.atualizarComputador(1, Map.of("otherserial", "000143", "states_id", 2));

        servidor.verify();
    }

    @Test
    void criaAInfocomQuandoOComputadorNaoTem() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Infocom")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.itemtype").value("Computer"))
                .andExpect(jsonPath("$.input.items_id").value(1))
                .andExpect(jsonPath("$.input.buy_date").value("2023-03-15"))
                .andExpect(jsonPath("$.input.warranty_duration").value(36))
                .andExpect(jsonPath("$.input.id").doesNotExist())
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":7,\"message\":\"\"}"));

        int id = glpi.gravarInfocom(1, null, new java.util.LinkedHashMap<>(Map.of("buy_date", "2023-03-15", "warranty_duration", 36)));

        assertThat(id).isEqualTo(7);
        servidor.verify();
    }

    @Test
    void atualizaAInfocomQuandoJaExiste() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Infocom/7")).andExpect(method(PUT))
                .andExpect(jsonPath("$.input.id").value(7))
                .andExpect(jsonPath("$.input.value").value(5890.0))
                .andExpect(jsonPath("$.input.warranty_date").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.input.itemtype").doesNotExist())
                .andRespond(json("[{\"7\":true,\"message\":\"\"}]"));

        java.util.Map<String, Object> campos = new java.util.LinkedHashMap<>();
        campos.put("value", new java.math.BigDecimal("5890.00"));
        campos.put("warranty_date", null); // null explícito apaga
        assertThat(glpi.gravarInfocom(1, 7, campos)).isEqualTo(7);
        servidor.verify();
    }

    @Test
    void fornecedorExistenteEAchadoSemDiferenciarMaiusculas() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FORNECEDORES))
                .andRespond(json("[{\"id\":3,\"name\":\"Dell Computadores\"},{\"id\":4,\"name\":\"Kabum\"}]"));
        // um POST aqui faria o MockRestServiceServer falhar

        assertThat(glpi.fornecedorPorNome("  dell COMPUTADORES ")).isEqualTo(3);
        servidor.verify();
    }

    @Test
    void criaOFornecedorQuandoNaoAcha() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FORNECEDORES)).andRespond(json("[{\"id\":3,\"name\":\"Dell Computadores\"}]"));
        servidor.expect(once(), requestTo(BASE + "/Supplier")).andExpect(method(POST))
                .andExpect(jsonPath("$.input.name").value("Kabum"))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":9,\"message\":\"\"}"));

        assertThat(glpi.fornecedorPorNome("Kabum")).isEqualTo(9);
        servidor.verify();
    }

    @Test
    void semDireitoNoGlpiVira403ComMensagemClara() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        // update sem direito: o GLPI responde 400 ERROR_GLPI_UPDATE com a mensagem de permissão
        servidor.expect(once(), requestTo(BASE + "/Computer/1")).andExpect(method(PUT))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(SEM_DIREITO));
        // create sem direito: 401 ERROR_RIGHT_MISSING, também numa sessão nova
        servidor.expect(once(), requestTo(BASE + "/Infocom")).andExpect(method(POST))
                .andExpect(header("Session-Token", "sessao-1"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-2"));
        servidor.expect(once(), requestTo(BASE + "/Infocom")).andExpect(method(POST))
                .andExpect(header("Session-Token", "sessao-2"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(SEM_LEITURA));

        assertThatThrownBy(() -> glpi.atualizarComputador(1, Map.of("otherserial", "X")))
                .isInstanceOf(GlpiSemPermissaoException.class)
                .hasMessage("O usuário do portal no GLPI não tem permissão para atualizar o computador. "
                        + "Confira os direitos do perfil Portal no GLPI.");
        assertThatThrownBy(() -> glpi.gravarInfocom(1, null, Map.of("bill", "NF 1")))
                .isInstanceOf(GlpiSemPermissaoException.class)
                .hasMessageContaining("criar a infocom");
        servidor.verify();
    }

    @Test
    void falsoNaRespostaDoPutTambemERecusa() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Infocom/7"))
                .andRespond(json("[{\"7\":false,\"message\":\"Você não tem permissão para executar esta ação.\"}]"));
        servidor.expect(once(), requestTo(BASE + "/Infocom/8"))
                .andRespond(json("[{\"8\":false,\"message\":\"Data inválida\"}]"));

        assertThatThrownBy(() -> glpi.gravarInfocom(1, 7, Map.of("bill", "NF 1"))).isInstanceOf(GlpiSemPermissaoException.class);
        assertThatThrownBy(() -> glpi.gravarInfocom(1, 8, Map.of("bill", "NF 1")))
                .isInstanceOf(GlpiRecusouException.class)
                .hasMessage("O GLPI recusou atualizar a infocom: Data inválida");
    }

    @Test
    void outraRecusaDoGlpiVira502ComAMensagemDele() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Computer/1"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("[\"ERROR_BAD_ARRAY\",\"input parameter must be an array of objects\"]"));

        assertThatThrownBy(() -> glpi.atualizarComputador(1, Map.of("otherserial", "X")))
                .isInstanceOf(GlpiRecusouException.class)
                .hasMessage("O GLPI recusou atualizar o computador: input parameter must be an array of objects");
    }

    @Test
    void glpiForaDoArNaEscritaVira503() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(BASE + "/Computer/1")).andRespond(withException(new SocketTimeoutException("timeout")));
        servidor.expect(once(), requestTo(BASE + "/Computer/1")).andRespond(withServerError());

        assertThatThrownBy(() -> glpi.atualizarComputador(1, Map.of("otherserial", "X")))
                .isInstanceOf(ServicoIndisponivelException.class)
                .hasMessage(GlpiClient.MENSAGEM_INDISPONIVEL);
        assertThatThrownBy(() -> glpi.atualizarComputador(1, Map.of("otherserial", "X")))
                .isInstanceOf(ServicoIndisponivelException.class);
    }

    @Test
    void computadorAtualSemCacheE404() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(times(2), requestTo(ATUAL)).andRespond(json("{\"id\":1,\"otherserial\":\"A\",\"_infocoms\":[]}"));
        servidor.expect(once(), requestTo(BASE + "/Computer/99?with_infocoms=true")).andRespond(withResourceNotFound());

        glpi.computadorAtual(1);
        assertThat(glpi.computadorAtual(1).path("otherserial").asString()).isEqualTo("A"); // sem cache: duas chamadas
        assertThatThrownBy(() -> glpi.computadorAtual(99)).isInstanceOf(EntityNotFoundException.class);
        servidor.verify();
    }

    @Test
    void invalidarDescartaOCacheDaListaEDoComputador() {
        montar(true);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(times(2), requestTo(LISTA)).andRespond(json(Fixtures.texto("computadores.json")));
        servidor.expect(times(2), requestTo(INVENTARIO)).andRespond(json(Fixtures.texto("ficha.json")));

        glpi.computadores();
        glpi.inventario(1);
        glpi.invalidar(1);
        glpi.computadores();
        glpi.inventario(1);

        servidor.verify();
    }

    // ---- Apoio ----

    private static org.springframework.test.web.client.ResponseCreator sessao(String token) {
        return json("{\"session_token\":\"" + token + "\"}");
    }

    private static org.springframework.test.web.client.ResponseCreator json(String corpo) {
        return withSuccess(corpo, MediaType.APPLICATION_JSON);
    }

    static final class Relogio extends Clock {
        private Instant agora;

        Relogio(Instant agora) {
            this.agora = agora;
        }

        void avancar(Duration d) {
            agora = agora.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return agora;
        }
    }
}
