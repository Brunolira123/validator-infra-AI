package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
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
import java.util.regex.Pattern;

/**
 * REST API legada do GLPI 11 (apirest.php). O GLPI é a fonte oficial do inventário e do patrimônio: o portal lê
 * tudo e grava só o patrimônio (otherserial e estado do computador, infocom e fornecedores).
 * <p>
 * Sessão: /initSession com App-Token + user_token; o Session-Token é reaproveitado e, num 401, uma sessão nova é
 * aberta uma única vez. Os tokens nunca vão para o log.
 * <p>
 * Leitura: cache em memória de 5 min (lista, SO e firmwares de todos, estados, fornecedores, inventário e ficha de
 * cada computador). Se o GLPI falhar, vale o último cache (mesmo vencido) com fonteDisponivel=false; sem cache, 503.
 * GLPI inacessível (conexão recusada ou timeout) faz esperar 1 min antes de tentar de novo.
 * <p>
 * Escrita: sem cache e sem fallback. Falta de direito no GLPI vira {@link GlpiSemPermissaoException} (403), GLPI
 * fora do ar vira 503 e outra recusa vira {@link GlpiRecusouException} (502). Depois de gravar, quem chama invalida
 * o cache do computador com {@link #invalidar(int)}.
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
    /** Recusa por direito: código da API ou a mensagem "You don't have permission" (em inglês ou traduzida). */
    private static final Pattern TEXTO_SEM_PERMISSAO =
            Pattern.compile("ERROR_RIGHT_MISSING|permission|permiss[aã]o", Pattern.CASE_INSENSITIVE);

    static final String URI_SESSAO = "/initSession";
    static final String URI_LISTA = "/Computer?expand_dropdowns=true&range=0-999";
    /** O que a lista e os alertas usam de cada computador. */
    static final String URI_INVENTARIO = "/Computer/{id}?expand_dropdowns=true&with_devices=true&with_disks=true"
            + "&with_softwares=true&with_infocoms=true&with_networkports=true";
    /** Ficha: o inventário mais histórico (_logs) e itens conectados (_connections, ex.: monitores). */
    static final String URI_FICHA = URI_INVENTARIO + "&with_logs=true&with_connections=true";
    static final String URI_SISTEMAS = "/Computer/{id}/Item_OperatingSystem?expand_dropdowns=true";
    /** SO de todos os itens numa chamada só (conferido no GLPI 11). */
    static final String URI_SISTEMAS_LOTE = "/Item_OperatingSystem?range=0-999&expand_dropdowns=true";
    /** ItemAntivirus é o nome no GLPI 11; ComputerAntivirus (GLPI 10) ainda responde, mas é o legado. */
    static final String URI_ANTIVIRUS = "/Computer/{id}/ItemAntivirus?expand_dropdowns=true";
    /** Versão e data da BIOS ficam no modelo do firmware, não no Item_DeviceFirmware do computador. */
    static final String URI_FIRMWARES = "/DeviceFirmware?range=0-999&expand_dropdowns=true";
    static final String URI_ESTADOS = "/State?range=0-999";
    static final String URI_FORNECEDORES = "/Supplier?range=0-999";
    /** Estado atual para a edição: sem expand_dropdowns, para vir com os ids (estado, fornecedor). */
    static final String URI_ATUAL = "/Computer/{id}?with_infocoms=true";
    static final String URI_COMPUTADOR = "/Computer/{id}";
    static final String URI_INFOCOMS = "/Infocom";
    static final String URI_INFOCOM = "/Infocom/{id}";
    static final String URI_FORNECEDOR_NOVO = "/Supplier";

    private static final JsonMapper JSON = JsonMapper.builder().build();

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
    private volatile Entrada<JsonNode> firmwares;
    private volatile Entrada<JsonNode> estados;
    private volatile Entrada<JsonNode> fornecedores;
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

    // ---- Leitura ----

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
     * Modelos de firmware (DeviceFirmware) com versão e data. Se o perfil não puder ler componentes, vem um array
     * vazio: a ficha sai sem versão e data da BIOS, sem derrubar nada.
     */
    public DadoGlpi<JsonNode> firmwares() {
        return obter(firmwares, () -> vazioSeRecusar(URI_FIRMWARES, "os firmwares"), e -> firmwares = e, "os firmwares");
    }

    /** Estados (State) cadastrados no GLPI, sem expand_dropdowns. */
    public DadoGlpi<JsonNode> estados() {
        return obter(estados, () -> get(URI_ESTADOS), e -> estados = e, "os estados");
    }

    /** Fornecedores (Supplier) cadastrados no GLPI. */
    public DadoGlpi<JsonNode> fornecedores() {
        return obter(fornecedores, () -> get(URI_FORNECEDORES), e -> fornecedores = e, "os fornecedores");
    }

    /**
     * GET /Computer/{id} sem histórico e conexões: é o que a lista e os alertas usam.
     *
     * @throws EntityNotFoundException se o computador não existe no GLPI
     */
    public DadoGlpi<JsonNode> inventario(int id) {
        return obter(inventarios.get(id), () -> get(URI_INVENTARIO, id), e -> inventarios.put(id, e),
                "o inventário do computador " + id);
    }

    /**
     * Ficha completa (inventário com histórico e conexões + SO + antivírus, três chamadas em paralelo).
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

    // ---- Escrita ----

    /**
     * Computador como está agora no GLPI, sem cache e sem expand_dropdowns (estado e fornecedor da infocom vêm como
     * id): é a base para saber o que mudou numa edição.
     */
    public JsonNode computadorAtual(int id) {
        return escrever(HttpMethod.GET, URI_ATUAL, null, "ler o computador", id);
    }

    /** PUT /Computer/{id} com os campos informados (ex.: otherserial, states_id). */
    public void atualizarComputador(int id, Map<String, Object> campos) {
        Map<String, Object> input = new LinkedHashMap<>(campos);
        input.put("id", id);
        conferirResultado(escrever(HttpMethod.PUT, URI_COMPUTADOR, Map.of("input", input), "atualizar o computador", id),
                "atualizar o computador");
    }

    /**
     * Grava a infocom do computador: atualiza a existente ou, se ele ainda não tem (infocomId null), cria com
     * itemtype=Computer e items_id.
     *
     * @return id da infocom
     */
    public int gravarInfocom(int computadorId, Integer infocomId, Map<String, Object> campos) {
        Map<String, Object> input = new LinkedHashMap<>(campos);
        if (infocomId == null) {
            input.put("itemtype", "Computer");
            input.put("items_id", computadorId);
            JsonNode resposta = escrever(HttpMethod.POST, URI_INFOCOMS, Map.of("input", input), "criar a infocom");
            return idCriado(resposta, "criar a infocom");
        }
        input.put("id", infocomId);
        conferirResultado(escrever(HttpMethod.PUT, URI_INFOCOM, Map.of("input", input), "atualizar a infocom", infocomId),
                "atualizar a infocom");
        return infocomId;
    }

    /**
     * Fornecedor pelo nome, sem diferenciar maiúsculas nem espaços nas pontas; cria se não existir. A busca é sempre
     * numa lista lida agora, para não criar duplicado com o cache vencido.
     *
     * @return id do fornecedor
     */
    public int fornecedorPorNome(String nome) {
        String procurado = nome.trim();
        JsonNode atuais = escrever(HttpMethod.GET, URI_FORNECEDORES, null, "ler os fornecedores");
        fornecedores = new Entrada<>(atuais, clock.instant());
        for (JsonNode f : atuais) {
            if (f.path("name").asString("").trim().equalsIgnoreCase(procurado) && f.path("id").asInt(0) > 0) {
                return f.path("id").asInt();
            }
        }
        JsonNode resposta = escrever(HttpMethod.POST, URI_FORNECEDOR_NOVO, Map.of("input", Map.of("name", procurado)),
                "criar o fornecedor");
        fornecedores = null;
        return idCriado(resposta, "criar o fornecedor");
    }

    /** Descarta o cache do computador (inventário e ficha) e o da lista, depois de uma gravação. */
    public void invalidar(int id) {
        inventarios.remove(id);
        fichas.remove(id);
        lista = null;
    }

    @PreDestroy
    void encerrar() {
        poolFichas.shutdownNow();
        poolSubchamadas.shutdownNow();
    }

    // ---- Implementação: leitura ----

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

    private JsonNode vazioSeRecusar(String uri, String oQue) {
        try {
            return get(uri);
        } catch (HttpClientErrorException e) {
            log.warn("GLPI recusou {} ({}); seguindo sem esse dado", oQue, e.getStatusCode());
            return JSON.createArrayNode();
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
        return comSessao(token -> chamar(token, HttpMethod.GET, uri, null, variaveis));
    }

    // ---- Implementação: escrita ----

    /** Chamada sem cache, com os erros do GLPI traduzidos para o portal (403, 404, 502, 503). */
    private JsonNode escrever(HttpMethod metodo, String uri, Object corpo, String acao, Object... variaveis) {
        exigirConfiguracao();
        String json = corpo == null ? null : JSON.writeValueAsString(corpo);
        try {
            return comSessao(token -> chamar(token, metodo, uri, json, variaveis));
        } catch (HttpClientErrorException e) {
            String resposta = e.getResponseBodyAsString();
            if (e.getStatusCode().value() == 404) {
                throw new EntityNotFoundException("Equipamento não encontrado no GLPI");
            }
            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403
                    || TEXTO_SEM_PERMISSAO.matcher(resposta).find()) {
                log.warn("GLPI negou {} ({}): {}", acao, e.getStatusCode(), resposta);
                throw new GlpiSemPermissaoException(semPermissao(acao));
            }
            log.warn("GLPI recusou {} ({}): {}", acao, e.getStatusCode(), resposta);
            throw new GlpiRecusouException("O GLPI recusou " + acao + ": " + mensagemDoGlpi(resposta));
        } catch (ResourceAccessException | HttpServerErrorException e) {
            log.warn("GLPI indisponível ao {}: {}", acao, e.getMessage());
            throw new ServicoIndisponivelException(MENSAGEM_INDISPONIVEL, e);
        }
    }

    static String semPermissao(String acao) {
        return "O usuário do portal no GLPI não tem permissão para " + acao
                + ". Confira os direitos do perfil Portal no GLPI.";
    }

    /** PUT responde [{"5": true, "message": ""}]; um false ali é recusa, mesmo com HTTP 200. */
    private static void conferirResultado(JsonNode resposta, String acao) {
        if (resposta == null) {
            return;
        }
        for (JsonNode item : resposta.isArray() ? resposta : List.of(resposta)) {
            if (!item.isObject()) continue;
            for (Map.Entry<String, JsonNode> campo : item.properties()) {
                if (!campo.getKey().equals("message") && campo.getValue().isBoolean() && !campo.getValue().booleanValue()) {
                    String mensagem = item.path("message").asString("");
                    if (TEXTO_SEM_PERMISSAO.matcher(mensagem).find()) {
                        throw new GlpiSemPermissaoException(semPermissao(acao));
                    }
                    throw new GlpiRecusouException("O GLPI recusou " + acao
                            + (mensagem.isBlank() ? "" : ": " + mensagem));
                }
            }
        }
    }

    /** POST responde {"id": 12, "message": ""}. */
    private static int idCriado(JsonNode resposta, String acao) {
        JsonNode item = resposta != null && resposta.isArray() && !resposta.isEmpty() ? resposta.get(0) : resposta;
        int id = item != null ? item.path("id").asInt(0) : 0;
        if (id <= 0) {
            String mensagem = item != null ? item.path("message").asString("") : "";
            if (TEXTO_SEM_PERMISSAO.matcher(mensagem).find()) {
                throw new GlpiSemPermissaoException(semPermissao(acao));
            }
            throw new GlpiRecusouException("O GLPI não devolveu o id ao " + acao
                    + (mensagem.isBlank() ? "" : ": " + mensagem));
        }
        return id;
    }

    /** Erro do GLPI vem como ["ERROR_GLPI_UPDATE", "mensagem"] ou [{"5": false, "message": "..."}]. */
    static String mensagemDoGlpi(String corpo) {
        try {
            JsonNode no = JSON.readTree(corpo);
            List<String> partes = new ArrayList<>();
            for (JsonNode item : no.isArray() ? no : List.of(no)) {
                if (item.isString() && !item.stringValue().startsWith("ERROR_")) {
                    partes.add(item.stringValue());
                } else if (item.isObject() && item.path("message").isString()) {
                    partes.add(item.path("message").stringValue());
                } else if (item.isArray()) {
                    item.forEach(m -> { if (m.isString()) partes.add(m.stringValue()); });
                }
            }
            String texto = String.join(" ", partes).trim();
            if (!texto.isEmpty()) {
                return texto;
            }
        } catch (RuntimeException e) {
            // corpo não é JSON: vai como veio
        }
        String bruto = corpo == null ? "" : corpo.trim();
        return bruto.isEmpty() ? "sem detalhe" : bruto.length() > 200 ? bruto.substring(0, 200) + "…" : bruto;
    }

    // ---- Sessão e HTTP ----

    private JsonNode comSessao(java.util.function.Function<String, JsonNode> chamada) {
        String token = sessao();
        try {
            return chamada.apply(token);
        } catch (HttpClientErrorException.Unauthorized e) {
            // O GLPI também responde 401 para falta de permissão: aí a sessão está boa e abrir outra não adianta
            if (e.getResponseBodyAsString().contains(SEM_PERMISSAO)) {
                throw e;
            }
            log.info("Sessão do GLPI recusada (401); abrindo uma nova");
            return chamada.apply(renovarSessao(token));
        }
    }

    private JsonNode chamar(String token, HttpMethod metodo, String uri, String json, Object... variaveis) {
        RestClient.RequestBodySpec req = restClient.method(metodo)
                .uri(uri, variaveis)
                .header("App-Token", appToken)
                .header("Session-Token", token);
        if (json != null) {
            req.contentType(MediaType.APPLICATION_JSON).body(json);
        }
        return req.retrieve().body(JsonNode.class);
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
