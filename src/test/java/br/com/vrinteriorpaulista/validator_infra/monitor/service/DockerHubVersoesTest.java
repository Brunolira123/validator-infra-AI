package br.com.vrinteriorpaulista.validator_infra.monitor.service;

import br.com.vrinteriorpaulista.validator_infra.monitor.service.DockerHubVersoes.VersaoPublicada;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DockerHubVersoes.VersoesPublicadas;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.GET;

class DockerHubVersoesTest {

    private static final String URL = "https://hub.test/v2/repositories/brunoliragarcia/validator/tags?page_size=100";

    private MockRestServiceServer servidor;
    private RelogioDeTeste relogio;
    private DockerHubVersoes hub;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        servidor = MockRestServiceServer.bindTo(builder).build();
        relogio = new RelogioDeTeste(Instant.parse("2026-11-13T12:00:00Z"));
        hub = new DockerHubVersoes(builder.build(), URL, relogio);
    }

    @Test
    void filtraTagsInvalidasEOrdenaPorSemver() {
        responder(URL, null, "latest", "2.9.0", "2.10.0", "2.10.0-rc1", "2.10.1-rc.2", "v2.11.0", "2.12",
                "2.13.0_beta", "dev", "2.4.2", "2.4.10", "1.0.0", "2.10.0-rc.10");

        VersoesPublicadas v = hub.listar();

        assertThat(v.fonteDisponivel()).isTrue();
        assertThat(v.versoes()).extracting(VersaoPublicada::versao)
                .containsExactly("2.10.1-rc.2", "2.10.0", "2.10.0-rc1", "2.10.0-rc.10", "2.9.0", "2.4.10", "2.4.2", "1.0.0");
        assertThat(v.versoes()).filteredOn(VersaoPublicada::preRelease).extracting(VersaoPublicada::versao)
                .containsExactly("2.10.1-rc.2", "2.10.0-rc1", "2.10.0-rc.10");
        // A mais nova ignora a pré-release acima dela
        assertThat(v.maisNova()).isEqualTo("2.10.0");
        assertThat(v.versoes().get(1).publicadaEm()).isEqualTo(Instant.parse("2026-11-13T14:10:00Z"));
        servidor.verify();
    }

    @Test
    void publicadaEmCaiParaLastUpdatedSemTagLastPushed() {
        servidor.expect(once(), requestTo(URL)).andRespond(withSuccess("""
                {"count":1,"next":null,"results":[{"name":"2.4.2","last_updated":"2026-11-10T10:00:00.123456Z","tag_status":"active"}]}
                """, MediaType.APPLICATION_JSON));

        assertThat(hub.listar().versoes().get(0).publicadaEm()).isEqualTo(Instant.parse("2026-11-10T10:00:00.123456Z"));
    }

    @Test
    void segueONextAteNoMaximoTresPaginas() {
        String p2 = URL + "&page=2";
        String p3 = URL + "&page=3";
        String p4 = URL + "&page=4";
        responder(URL, p2, "1.0.0");
        responder(p2, p3, "1.1.0");
        responder(p3, p4, "1.2.0");
        // p4 não é pedida: o servidor falharia com requisição inesperada

        assertThat(hub.listar().versoes()).extracting(VersaoPublicada::versao).containsExactly("1.2.0", "1.1.0", "1.0.0");
        servidor.verify();
    }

    @Test
    void cacheDeDezMinutos() {
        responder(URL, null, "2.4.1");
        hub.listar();
        relogio.avancar(Duration.ofMinutes(9));
        assertThat(hub.listar().maisNova()).isEqualTo("2.4.1");
        servidor.verify();

        servidor.reset();
        responder(URL, null, "2.4.2", "2.4.1");
        relogio.avancar(Duration.ofMinutes(2));
        assertThat(hub.listar().maisNova()).isEqualTo("2.4.2");
        servidor.verify();
    }

    @Test
    void dockerHubForaUsaOUltimoCacheValido() {
        responder(URL, null, "2.4.1");
        hub.listar();

        servidor.reset();
        servidor.expect(once(), requestTo(URL)).andRespond(withServerError());
        relogio.avancar(Duration.ofMinutes(11));
        VersoesPublicadas v = hub.listar();
        assertThat(v.fonteDisponivel()).isTrue();
        assertThat(v.maisNova()).isEqualTo("2.4.1");
        servidor.verify();

        // Logo depois da falha não tenta de novo (nenhuma requisição esperada)
        servidor.reset();
        relogio.avancar(Duration.ofSeconds(30));
        assertThat(hub.listar().maisNova()).isEqualTo("2.4.1");
        servidor.verify();

        // Passada a espera, tenta de novo e atualiza
        responder(URL, null, "2.4.3");
        relogio.avancar(Duration.ofMinutes(1));
        assertThat(hub.listar().maisNova()).isEqualTo("2.4.3");
        servidor.verify();
    }

    @Test
    void semCacheEComODockerHubForaAFonteFicaIndisponivel() {
        servidor.expect(once(), requestTo(URL)).andRespond(withServerError());

        VersoesPublicadas v = hub.listar();

        assertThat(v.fonteDisponivel()).isFalse();
        assertThat(v.versoes()).isEmpty();
        assertThat(v.maisNova()).isNull();
    }

    @Test
    void falhaNaSegundaPaginaNaoTrocaOCache() {
        responder(URL, null, "2.4.1");
        hub.listar();

        servidor.reset();
        String p2 = URL + "&page=2";
        responder(URL, p2, "9.9.9");
        servidor.expect(once(), requestTo(p2)).andRespond(withServerError());
        relogio.avancar(Duration.ofMinutes(11));

        assertThat(hub.listar().versoes()).extracting(VersaoPublicada::versao).containsExactly("2.4.1");
    }

    private void responder(String url, String next, String... tags) {
        String results = Stream.of(tags)
                .map(t -> "{\"name\":\"" + t + "\",\"tag_last_pushed\":\"2026-11-13T14:10:00Z\",\"last_updated\":\"2026-11-13T14:11:00Z\"}")
                .collect(Collectors.joining(","));
        servidor.expect(once(), requestTo(url)).andExpect(method(GET))
                .andRespond(withSuccess("{\"count\":%d,\"next\":%s,\"results\":[%s]}".formatted(
                        tags.length, next == null ? "null" : "\"" + next + "\"", results), MediaType.APPLICATION_JSON));
    }

    private static final class RelogioDeTeste extends Clock {
        private Instant agora;

        RelogioDeTeste(Instant agora) {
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
