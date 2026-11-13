package br.com.vrinteriorpaulista.validator_infra.monitor.service;

import br.com.vrinteriorpaulista.validator_infra.monitor.dto.OrdemVersao;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Versões do agente publicadas no Docker Hub (imagem do agente). API pública, sem chave.
 * <p>
 * Cache em memória de 10 min. Se o Docker Hub falhar, vale o último cache (mesmo vencido); sem cache nenhum,
 * a fonte fica indisponível e a lista vem vazia. Depois de uma falha espera 1 min antes de tentar de novo,
 * para a tela não pagar o timeout a cada requisição enquanto o Docker Hub estiver fora.
 */
@Component
@Slf4j
public class DockerHubVersoes {

    /** Mesma regex do vrip-updater: 1.2.3 ou 1.2.3-rc1 / 1.2.3-rc.1. */
    static final Pattern TAG_VALIDA = Pattern.compile("^[0-9]+\\.[0-9]+\\.[0-9]+(-[A-Za-z0-9.]+)?$");
    static final int MAX_PAGINAS = 3;
    static final Duration VALIDADE_CACHE = Duration.ofMinutes(10);
    static final Duration ESPERA_APOS_FALHA = Duration.ofMinutes(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    /** Maior primeiro; pré-release abaixo da versão final correspondente. */
    static final Comparator<VersaoPublicada> DA_MAIOR_PARA_A_MENOR =
            Comparator.comparing(VersaoPublicada::versao, OrdemVersao.COMPARADOR).reversed();

    private final RestClient restClient;
    private final String url;
    private final Clock clock;

    private List<VersaoPublicada> cache;
    private Instant cacheEm;
    private Instant ultimaFalhaEm;

    @Autowired
    public DockerHubVersoes(RestClient.Builder builder,
                            @Value("${app.monitor.dockerhub-tags-url:https://hub.docker.com/v2/repositories/brunoliragarcia/validator/tags?page_size=100}") String url) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(TIMEOUT);
        this.restClient = builder.requestFactory(requestFactory).build();
        this.url = url;
        this.clock = Clock.systemUTC();
    }

    /** Para testes com MockRestServiceServer e relógio controlado. */
    DockerHubVersoes(RestClient restClient, String url, Clock clock) {
        this.restClient = restClient;
        this.url = url;
        this.clock = clock;
    }

    public synchronized VersoesPublicadas listar() {
        Instant agora = clock.instant();
        if (cache != null && agora.isBefore(cacheEm.plus(VALIDADE_CACHE))) {
            return new VersoesPublicadas(true, cache);
        }
        if (ultimaFalhaEm != null && agora.isBefore(ultimaFalhaEm.plus(ESPERA_APOS_FALHA))) {
            return comoEsta();
        }
        try {
            cache = buscar();
            cacheEm = agora;
            ultimaFalhaEm = null;
            return new VersoesPublicadas(true, cache);
        } catch (RuntimeException e) {
            ultimaFalhaEm = agora;
            log.warn("Docker Hub indisponível ao listar as versões do agente ({}); {}", e.getMessage(),
                    cache != null ? "usando o cache de " + cacheEm : "sem cache");
            return comoEsta();
        }
    }

    private VersoesPublicadas comoEsta() {
        return cache != null ? new VersoesPublicadas(true, cache) : new VersoesPublicadas(false, List.of());
    }

    private List<VersaoPublicada> buscar() {
        Map<String, VersaoPublicada> versoes = new LinkedHashMap<>();
        String proxima = url;
        for (int pagina = 0; pagina < MAX_PAGINAS && proxima != null && !proxima.isBlank(); pagina++) {
            PaginaTags resposta = restClient.get().uri(URI.create(proxima)).retrieve().body(PaginaTags.class);
            if (resposta == null) break;
            if (resposta.results() != null) {
                for (Tag t : resposta.results()) {
                    if (t.name() != null && TAG_VALIDA.matcher(t.name()).matches()) {
                        versoes.putIfAbsent(t.name(), new VersaoPublicada(t.name(), t.publicadaEm(), t.name().contains("-")));
                    }
                }
            }
            proxima = resposta.next();
        }
        List<VersaoPublicada> lista = new ArrayList<>(versoes.values());
        lista.sort(DA_MAIOR_PARA_A_MENOR);
        return List.copyOf(lista);
    }

    public record VersaoPublicada(String versao, Instant publicadaEm, boolean preRelease) {}

    public record VersoesPublicadas(boolean fonteDisponivel, List<VersaoPublicada> versoes) {

        /** Maior versão que não é pré-release; null se não houver. */
        public String maisNova() {
            return versoes.stream().filter(v -> !v.preRelease()).map(VersaoPublicada::versao).findFirst().orElse(null);
        }

        public boolean contem(String versao) {
            return versoes.stream().anyMatch(v -> v.versao().equals(versao));
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PaginaTags(String next, List<Tag> results) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Tag(String name,
               @JsonProperty("tag_last_pushed") Instant tagLastPushed,
               @JsonProperty("last_updated") Instant lastUpdated) {
        Instant publicadaEm() {
            return tagLastPushed != null ? tagLastPushed : lastUpdated;
        }
    }
}
