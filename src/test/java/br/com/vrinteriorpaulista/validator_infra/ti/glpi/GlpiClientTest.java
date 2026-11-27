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
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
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
    private static final String FICHA = BASE + "/Computer/1?expand_dropdowns=true&with_devices=true&with_disks=true"
            + "&with_softwares=true&with_infocoms=true&with_networkports=true";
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
    void semPermissaoNoAntivirusAFichaSegueSemEleENaoAbreOutraSessao() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FICHA)).andRespond(json(Fixtures.texto("ficha.json")));
        servidor.expect(once(), requestTo(SISTEMAS)).andRespond(json(Fixtures.texto("sistema-operacional.json")));
        servidor.expect(once(), requestTo(ANTIVIRUS))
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
                + "&with_softwares=true&with_infocoms=true&with_networkports=true")).andRespond(withResourceNotFound());
        servidor.expect(once(), requestTo(BASE + "/Computer/99/Item_OperatingSystem?expand_dropdowns=true")).andRespond(withResourceNotFound());
        servidor.expect(once(), requestTo(BASE + "/Computer/99/ItemAntivirus?expand_dropdowns=true")).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> glpi.ficha(99)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void inventariosEmLoteDevolvemVazioQuandoOGlpiFalhaSemCache() {
        montar(false);
        servidor.expect(once(), requestTo(SESSAO)).andRespond(sessao("sessao-1"));
        servidor.expect(once(), requestTo(FICHA)).andRespond(withServerError());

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
