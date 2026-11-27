package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * REST API legada do GLPI 11 (apirest.php), só leitura. O GLPI é a fonte oficial do inventário; o portal não grava
 * nada lá.
 * <p>
 * Sessão: /initSession com App-Token + user_token; o Session-Token é reaproveitado e, num 401, uma sessão nova é
 * aberta uma única vez. Os tokens nunca vão para o log.
 * <p>
 * Cache em memória de 5 min para a lista, para o SO de todos os computadores, para o inventário de cada um e para cada
 * ficha. Se o GLPI falhar, vale o último cache (mesmo vencido)
 * com fonteDisponivel=false; sem cache, 503. GLPI inacessível (conexão recusada ou timeout) faz esperar 1 min antes
 * de tentar de novo, para a tela não pagar o timeout de cada ficha enquanto ele estiver fora.
 */
@Component
@Slf4j
public class GlpiClient {

    public static final String MENSAGEM_NAO_CONFIGURADA = "Integração com o GLPI não configurada";
    static final String MENSAGEM_INDISPONIVEL = "GLPI indisponível no momento. Tente novamente em instantes.";

    static final Duration VALIDADE_CACHE = Duration.ofMinutes(5);
    static final Duration ESPERA_APOS_FALHA = Duration.ofMinutes(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** Inventários lidos ao mesmo tempo na montagem da lista. */
    private static final int FICHAS_EM_PARALELO = 4;

    static final String SEM_PERMISSAO = "ERROR_RIGHT_MISSING";

    static final String URI_SESSAO = "/initSession";
    static final String URI_LISTA = "/Computer?expand_dropdowns=true&range=0-999";
    static final String URI_FICHA = "/Computer/{id}?expand_dropdowns=true&with_devices=true&with_disks=true"
            + "&with_softwares=true&with_infocoms=true&with_networkports=true";
    static final String URI_SISTEMAS = "/Computer/{id}/Item_OperatingSystem?expand_dropdowns=true";
    /** SO de todos os itens numa chamada só (conferido no GLPI 11: responde 200 com o perfil Observer). */
    static final String URI_SISTEMAS_LOTE = "/Item_OperatingSystem?range=0-999&expand_dropdowns=true";
    /** ItemAntivirus é o nome no GLPI 11; ComputerAntivirus (GLPI 10) ainda responde, mas é o legado. */
    static final String URI_ANTIVIRUS = "/Computer/{id}/ItemAntivirus?expand_dropdowns=true";

    private final RestClient restClient;
    private final String appToken;
    private final String userToken;
    private final boolean configurado;
    private final Clock clock;
    private final ExecutorService poolFichas = Executors.newFixedThreadPool(FICHAS_EM_PARALELO, threads("glpi-ficha"));
    /** Separado do poolFichas: uma ficha espera as suas subchamadas, e no mesmo pool isso poderia travar. */
    private final ExecutorService poolSubchamadas = Executors.newFixedThreadPool(FICHAS_EM_PARALELO * 2, threads("glpi-sub"));

    private final Object travaSessao = new Object();
    private String sessionToken;
    private volatile Instant indisponivelAte;
    private volatile Entrada<JsonNode> lista;
    private volatile Entrada<JsonNode> sistemasLote;
    private final Map<Integer, Entrada<JsonNode>> inventarios = new ConcurrentHashMap<>();
    private final Map<Integer, Entrada<FichaGlpi>> fichas = new ConcurrentHashMap<>();

    @Autowired
    public GlpiClient(RestClient.Builder builder,
                      @Value("${app.ti.glpi.url:}") String url,
                      @Value("${app.ti.glpi.app-token:}") String appToken,
                      @Value("${app.ti.glpi.user-token:}") String userToken) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(TIMEOUT);
        this.configurado = preenchido(url) && preenchido(appToken) && preenchido(userToken);
        this.restClient = builder
                .baseUrl(configurado ? urlDaApi(url) : "http://glpi-nao-configurado")
                .requestFactory(requestFactory)
                .build();
        this.appToken = appToken;
        this.userToken = userToken;
        this.clock = Clock.systemUTC();
        if (!configurado) {
            log.info("Módulo TI Interna desligado: defina GLPI_URL, GLPI_APP_TOKEN e GLPI_USER_TOKEN");
        }
    }

    /** Para testes com MockRestServiceServer (o RestClient já vem com a base .../apirest.php) e relógio controlado. */
    GlpiClient(RestClient restClient, String appToken, String userToken, Clock clock) {
        this.restClient = restClient;
        this.appToken = appToken;
        this.userToken = userToken;
        this.configurado = preenchido(appToken) && preenchido(userToken);
        this.clock = clock;
    }

    public boolean configurado() {
        return configurado;
    }

    /** Array de computadores, como o GLPI devolve (inclui templates; os excluídos não vêm). */
    public DadoGlpi<JsonNode> computadores() {
        return obter(lista, () -> get(URI_LISTA), e -> lista = e, "a lista de computadores");
    }

    /**
     * Item_OperatingSystem de todos os itens (array). Com expand_dropdowns, items_id vem com o NOME do computador; o
     * id fica no link rel=Computer.
     */
    public DadoGlpi<JsonNode> sistemasOperacionais() {
        return obter(sistemasLote, () -> get(URI_SISTEMAS_LOTE), e -> sistemasLote = e, "o SO dos computadores");
    }

    /**
     * GET /Computer/{id} completo (devices, discos, softwares, infocoms, rede), sem SO e antivírus: é o que a lista e
     * os alertas usam.
     *
     * @throws EntityNotFoundException se o computador não existe no GLPI
     */
    public DadoGlpi<JsonNode> inventario(int id) {
        return obter(inventarios.get(id), () -> get(URI_FICHA, id), e -> inventarios.put(id, e),
                "o inventário do computador " + id);
    }

    /**
     * Ficha completa (inventário + SO + antivírus, três chamadas em paralelo).
     *
     * @throws EntityNotFoundException se o computador não existe no GLPI
     */
    public DadoGlpi<FichaGlpi> ficha(int id) {
        return obter(fichas.get(id), () -> buscarFicha(id), e -> fichas.put(id, e), "a ficha do computador " + id);
    }

    /**
     * Inventários de vários computadores, lidos em paralelo (cada um com o seu cache). O que não pôde ser lido nem
     * tinha cache vem com dados null: fonteDisponivel=false se o GLPI falhou, true se o computador sumiu.
     */
    public Map<Integer, DadoGlpi<JsonNode>> inventarios(Collection<Integer> ids) {
        exigirConfiguracao();
        Map<Integer, CompletableFuture<DadoGlpi<JsonNode>>> futuros = new LinkedHashMap<>();
        for (Integer id : ids) {
            futuros.put(id, CompletableFuture.supplyAsync(() -> inventarioOuVazio(id), poolFichas));
        }
        Map<Integer, DadoGlpi<JsonNode>> resultado = new LinkedHashMap<>();
        futuros.forEach((id, futuro) -> resultado.put(id, futuro.join()));
        return resultado;
    }

    @PreDestroy
    void encerrar() {
        poolFichas.shutdownNow();
        poolSubchamadas.shutdownNow();
    }

    private DadoGlpi<JsonNode> inventarioOuVazio(int id) {
        try {
            return inventario(id);
        } catch (EntityNotFoundException e) {
            return new DadoGlpi<>(null, true, null);
        } catch (ServicoIndisponivelException e) {
            return new DadoGlpi<>(null, false, null);
        }
    }

    private FichaGlpi buscarFicha(int id) {
        sessao(); // abre a sessão antes de disparar as três chamadas
        CompletableFuture<JsonNode> sistemas =
                CompletableFuture.supplyAsync(() -> opcional(URI_SISTEMAS, id, "o sistema operacional"), poolSubchamadas);
        CompletableFuture<JsonNode> antivirus =
                CompletableFuture.supplyAsync(() -> opcional(URI_ANTIVIRUS, id, "o antivírus"), poolSubchamadas);
        JsonNode computador = get(URI_FICHA, id);
        inventarios.put(id, new Entrada<>(computador, clock.instant())); // a lista aproveita
        return new FichaGlpi(computador, aguardar(sistemas), aguardar(antivirus));
    }

    /** SO e antivírus não derrubam a ficha: se o GLPI recusar (perfil sem direito, por exemplo), ficam null. */
    private JsonNode opcional(String uri, int id, String oQue) {
        try {
            return get(uri, id);
        } catch (HttpClientErrorException e) {
            log.warn("GLPI recusou {} do computador {} ({}); a ficha segue sem esse dado", oQue, id, e.getStatusCode());
            return null;
        }
    }

    private <T> DadoGlpi<T> obter(Entrada<T> atual, Supplier<T> busca, Consumer<Entrada<T>> guardar, String oQue) {
        exigirConfiguracao();
        Instant agora = clock.instant();
        if (atual != null && agora.isBefore(atual.em().plus(VALIDADE_CACHE))) {
            return new DadoGlpi<>(atual.dados(), true, atual.em());
        }
        Instant espera = indisponivelAte;
        if (espera != null && agora.isBefore(espera)) {
            return doCache(atual, null);
        }
        try {
            T dados = busca.get();
            guardar.accept(new Entrada<>(dados, agora));
            indisponivelAte = null;
            return new DadoGlpi<>(dados, true, agora);
        } catch (HttpClientErrorException.NotFound e) {
            throw new EntityNotFoundException("Equipamento não encontrado no GLPI");
        } catch (ResourceAccessException e) {
            indisponivelAte = agora.plus(ESPERA_APOS_FALHA);
            log.warn("GLPI inacessível ao ler {} ({}); {}", oQue, e.getMessage(), origem(atual));
            return doCache(atual, e);
        } catch (RuntimeException e) {
            log.warn("GLPI falhou ao ler {} ({}); {}", oQue, e.getMessage(), origem(atual));
            return doCache(atual, e);
        }
    }

    private static <T> DadoGlpi<T> doCache(Entrada<T> atual, Throwable causa) {
        if (atual == null) {
            throw new ServicoIndisponivelException(MENSAGEM_INDISPONIVEL, causa);
        }
        return new DadoGlpi<>(atual.dados(), false, atual.em());
    }

    private static String origem(Entrada<?> atual) {
        return atual != null ? "usando o cache de " + atual.em() : "sem cache";
    }

    private JsonNode get(String uri, Object... variaveis) {
        String token = sessao();
        try {
            return chamar(token, uri, variaveis);
        } catch (HttpClientErrorException.Unauthorized e) {
            // O GLPI também responde 401 para falta de permissão (ex.: _logs no perfil Observer): aí a sessão
            // está boa e abrir outra não adianta
            if (e.getResponseBodyAsString().contains(SEM_PERMISSAO)) {
                throw e;
            }
            log.info("Sessão do GLPI recusada (401); abrindo uma nova");
            return chamar(renovarSessao(token), uri, variaveis);
        }
    }

    private JsonNode chamar(String token, String uri, Object... variaveis) {
        return restClient.get()
                .uri(uri, variaveis)
                .header("App-Token", appToken)
                .header("Session-Token", token)
                .retrieve()
                .body(JsonNode.class);
    }

    private String sessao() {
        synchronized (travaSessao) {
            if (sessionToken == null) {
                sessionToken = abrirSessao();
            }
            return sessionToken;
        }
    }

    /** Se outra thread já trocou a sessão recusada, usa a nova em vez de abrir mais uma. */
    private String renovarSessao(String recusada) {
        synchronized (travaSessao) {
            if (sessionToken != null && !sessionToken.equals(recusada)) {
                return sessionToken;
            }
            sessionToken = null;
            sessionToken = abrirSessao();
            return sessionToken;
        }
    }

    private String abrirSessao() {
        JsonNode resposta = restClient.get()
                .uri(URI_SESSAO)
                .header("App-Token", appToken)
                .header(HttpHeaders.AUTHORIZATION, "user_token " + userToken)
                .retrieve()
                .body(JsonNode.class);
        JsonNode token = resposta != null ? resposta.get("session_token") : null;
        if (token == null || !token.isString() || token.stringValue().isBlank()) {
            throw new IllegalStateException("GLPI não devolveu o session_token");
        }
        return token.stringValue();
    }

    /** @throws ServicoIndisponivelException (503) se faltar GLPI_URL, GLPI_APP_TOKEN ou GLPI_USER_TOKEN */
    public void exigirConfiguracao() {
        if (!configurado) {
            throw new ServicoIndisponivelException(MENSAGEM_NAO_CONFIGURADA, null);
        }
    }

    private static JsonNode aguardar(CompletableFuture<JsonNode> futuro) {
        try {
            return futuro.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException causa) {
                throw causa;
            }
            throw e;
        }
    }

    /** Aceita GLPI_URL com ou sem /apirest.php no fim. */
    static String urlDaApi(String url) {
        String base = url.trim().replaceAll("/+$", "");
        return base.endsWith("/apirest.php") ? base : base + "/apirest.php";
    }

    private static boolean preenchido(String valor) {
        return valor != null && !valor.isBlank();
    }

    private static ThreadFactory threads(String prefixo) {
        AtomicInteger contador = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, prefixo + "-" + contador.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    private record Entrada<T>(T dados, Instant em) {}
}
