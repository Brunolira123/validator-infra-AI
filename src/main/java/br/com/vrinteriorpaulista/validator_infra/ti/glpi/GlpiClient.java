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
 * tudo e grava o patrimônio (otherserial, estado, infocom e fornecedores) de computadores, monitores, periféricos e
 * impressoras, cadastra periféricos (com tipo, fabricante e modelo) e liga periféricos aos computadores. Nada é
 * apagado no GLPI, a não ser a ligação periférico-computador ao desvincular.
 * <p>
 * Sessão: /initSession com App-Token + user_token; o Session-Token é reaproveitado e, num 401 ou num
 * ERROR_RIGHT_MISSING, uma sessão nova é aberta uma única vez (o GLPI fixa os direitos do perfil ao abrir a sessão,
 * então um direito dado depois só vale numa sessão nova). Os tokens nunca vão para o log.
 * <p>
 * Leitura: cache em memória de 5 min (lista, SO e firmwares de todos, estados, fornecedores, monitores,
 * periféricos, impressoras, ligações, infocoms e tipos de periférico em lote; inventário e ficha de cada computador). Se o GLPI falhar, vale o último cache (mesmo vencido) com fonteDisponivel=false; sem cache, 503.
 * ERROR_RIGHT_MISSING também na sessão nova vira {@link GlpiSemPermissaoDeLeituraException} (403).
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
    /** Itens de um tipo (Monitor, Peripheral, Printer) em lote. */
    static final String URI_ITENS = "/{itemtype}?expand_dropdowns=true&range=0-999";
    /** Um item sem expand_dropdowns (estado e fornecedor como id), para a edição. */
    static final String URI_ITEM_ATUAL = "/{itemtype}/{id}?with_infocoms=true";
    static final String URI_ITEM = "/{itemtype}/{id}";
    static final String URI_NOVO = "/{itemtype}";
    static final String URI_LISTA_SIMPLES = "/{itemtype}?range=0-999";
    /** Infocoms de todos os itens numa chamada (sem expand: items_id e suppliers_id como id). */
    static final String URI_INFOCOMS_LOTE = "/Infocom?range=0-999";
    static final String URI_TIPOS_PERIFERICO = "/PeripheralType?range=0-999";
    /**
     * Ligação periférico/monitor/impressora ao computador. No GLPI 11 é Glpi\Asset\Asset_PeripheralAsset (campos
     * itemtype_asset, items_id_asset, itemtype_peripheral, items_id_peripheral, como vêm em _connections); no GLPI 10
     * era Computer_Item. Tenta nessa ordem e guarda o que respondeu.
     */
    static final List<String> LIGACOES = List.of("Glpi\\Asset\\Asset_PeripheralAsset", "Computer_Item");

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
    private volatile Entrada<JsonNode> ligacoes;
    private volatile Entrada<JsonNode> infocoms;
    private volatile Entrada<JsonNode> tiposPeriferico;
    private final Map<String, Entrada<JsonNode>> itensPorTipo = new ConcurrentHashMap<>();
    /** Nome da ligação que respondeu (Asset_PeripheralAsset ou Computer_Item). */
    private volatile String ligacao;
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
     * Itens de um tipo do GLPI (Monitor, Peripheral, Printer), em lote, com expand_dropdowns. Sem direito de leitura,
     * vem vazio (com um aviso no log) para não derrubar a lista de patrimônio.
     */
    public DadoGlpi<JsonNode> itens(String itemtype) {
        return obter(itensPorTipo.get(itemtype), () -> vazioSeRecusar(URI_ITENS, "os itens " + itemtype, itemtype),
                e -> itensPorTipo.put(itemtype, e), "os itens " + itemtype);
    }

    /**
     * Ligações de periféricos, monitores e impressoras aos computadores, em lote. Normalizadas para
     * {id, itemtype_asset, items_id_asset, itemtype_peripheral, items_id_peripheral, is_dynamic}, venham de
     * Asset_PeripheralAsset (GLPI 11) ou de Computer_Item (GLPI 10).
     */
    public DadoGlpi<JsonNode> ligacoes() {
        return obter(ligacoes, this::lerLigacoes, e -> ligacoes = e, "as ligações dos periféricos");
    }

    /** Infocoms de todos os itens (array, sem expand_dropdowns). */
    public DadoGlpi<JsonNode> infocoms() {
        return obter(infocoms, () -> vazioSeRecusar(URI_INFOCOMS_LOTE, "as infocoms"), e -> infocoms = e, "as infocoms");
    }

    /** Tipos de periférico (PeripheralType). */
    public DadoGlpi<JsonNode> tiposPeriferico() {
        return obter(tiposPeriferico, () -> get(URI_TIPOS_PERIFERICO), e -> tiposPeriferico = e, "os tipos de periférico");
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

    /** Item como está agora, sem cache e sem expand_dropdowns. Computer usa {@link #computadorAtual(int)}. */
    public JsonNode itemAtual(String itemtype, int id) {
        if ("Computer".equals(itemtype)) {
            return computadorAtual(id);
        }
        return escrever(HttpMethod.GET, URI_ITEM_ATUAL, null, "ler o " + rotulo(itemtype), itemtype, id);
    }

    /** PUT /{itemtype}/{id}. Computer usa {@link #atualizarComputador(int, Map)}. */
    public void atualizarItem(String itemtype, int id, Map<String, Object> campos) {
        if ("Computer".equals(itemtype)) {
            atualizarComputador(id, campos);
            return;
        }
        Map<String, Object> input = new LinkedHashMap<>(campos);
        input.put("id", id);
        String acao = "atualizar o " + rotulo(itemtype);
        conferirResultado(escrever(HttpMethod.PUT, URI_ITEM, Map.of("input", input), acao, itemtype, id), acao);
    }

    /** POST /{itemtype}. @return id do item criado */
    public int criarItem(String itemtype, Map<String, Object> campos) {
        String acao = "cadastrar o " + rotulo(itemtype);
        int id = idCriado(escrever(HttpMethod.POST, URI_NOVO, Map.of("input", campos), acao, itemtype), acao);
        itensPorTipo.remove(itemtype);
        return id;
    }

    /**
     * Item de uma lista suspensa pelo nome (PeripheralType, Manufacturer, PeripheralModel...), sem diferenciar
     * maiúsculas nem espaços nas pontas; cria se não existir. Sempre numa lista lida agora.
     *
     * @return id do item
     */
    public int cadastroPorNome(String itemtype, String nome, String oQue) {
        String procurado = nome.trim();
        JsonNode atuais = escrever(HttpMethod.GET, URI_LISTA_SIMPLES, null, "ler " + oQue, itemtype);
        for (JsonNode f : atuais) {
            if (f.path("name").asString("").trim().equalsIgnoreCase(procurado) && f.path("id").asInt(0) > 0) {
                return f.path("id").asInt();
            }
        }
        String acao = "criar " + oQue;
        int id = idCriado(escrever(HttpMethod.POST, URI_NOVO, Map.of("input", Map.of("name", procurado)), acao, itemtype), acao);
        if ("PeripheralType".equals(itemtype)) tiposPeriferico = null;
        if ("Supplier".equals(itemtype)) fornecedores = null;
        return id;
    }

    /**
     * Ligações atuais de um periférico, monitor ou impressora, lidas agora (sem cache), já normalizadas como em
     * {@link #ligacoes()}.
     */
    public List<JsonNode> ligacoesDoItem(String itemtype, int id) {
        String nome = nomeDaLigacao();
        JsonNode todas = escrever(HttpMethod.GET, URI_LISTA_SIMPLES, null, "ler as ligações", nome);
        List<JsonNode> doItem = new ArrayList<>();
        for (JsonNode l : normalizarLigacoes(todas, nome)) {
            if (itemtype.equals(l.path("itemtype_peripheral").asString("")) && l.path("items_id_peripheral").asInt(0) == id) {
                doItem.add(l);
            }
        }
        return doItem;
    }

    /** Liga o item ao computador. @return id da ligação */
    public int vincular(String itemtype, int id, int computadorId) {
        String nome = nomeDaLigacao();
        Map<String, Object> input = new LinkedHashMap<>();
        if (nome.equals("Computer_Item")) {
            input.put("computers_id", computadorId);
            input.put("itemtype", itemtype);
            input.put("items_id", id);
        } else {
            input.put("itemtype_asset", "Computer");
            input.put("items_id_asset", computadorId);
            input.put("itemtype_peripheral", itemtype);
            input.put("items_id_peripheral", id);
        }
        int criada = idCriado(escrever(HttpMethod.POST, URI_NOVO, Map.of("input", input), "ligar ao computador", nome),
                "ligar ao computador");
        ligacoes = null;
        return criada;
    }

    /** Troca o computador de uma ligação existente. */
    public void moverVinculo(int ligacaoId, int computadorId) {
        String nome = nomeDaLigacao();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("id", ligacaoId);
        input.put(nome.equals("Computer_Item") ? "computers_id" : "items_id_asset", computadorId);
        conferirResultado(escrever(HttpMethod.PUT, URI_ITEM, Map.of("input", input), "trocar o computador", nome, ligacaoId),
                "trocar o computador");
        ligacoes = null;
    }

    /** Apaga só a ligação (o periférico continua no GLPI). */
    public void desvincular(int ligacaoId) {
        String nome = nomeDaLigacao();
        conferirResultado(escrever(HttpMethod.DELETE, URI_ITEM, null, "desligar do computador", nome, ligacaoId),
                "desligar do computador");
        ligacoes = null;
    }

    /** Descarta o cache da lista do tipo, das ligações e das infocoms, depois de gravar num item. */
    public void invalidarItem(String itemtype, int id) {
        if ("Computer".equals(itemtype)) {
            invalidar(id);
        } else {
            itensPorTipo.remove(itemtype);
        }
        ligacoes = null;
        infocoms = null;
    }

    /**
     * Grava a infocom do computador: atualiza a existente ou, se ele ainda não tem (infocomId null), cria com
     * itemtype=Computer e items_id.
     *
     * @return id da infocom
     */
    public int gravarInfocom(int computadorId, Integer infocomId, Map<String, Object> campos) {
        return gravarInfocom("Computer", computadorId, infocomId, campos);
    }

    /** Grava a infocom de qualquer item (cria com itemtype e items_id quando infocomId é null). */
    public int gravarInfocom(String itemtype, int itemId, Integer infocomId, Map<String, Object> campos) {
        Map<String, Object> input = new LinkedHashMap<>(campos);
        infocoms = null;
        if (infocomId == null) {
            input.put("itemtype", itemtype);
            input.put("items_id", itemId);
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
        infocoms = null;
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

    private JsonNode vazioSeRecusar(String uri, String oQue, Object... variaveis) {
        try {
            return get(uri, variaveis);
        } catch (HttpClientErrorException e) {
            log.warn("GLPI recusou {} ({}); seguindo sem esse dado", oQue, e.getStatusCode());
            return JSON.createArrayNode();
        }
    }

    private JsonNode lerLigacoes() {
        String nome = ligacao;
        List<String> tentativas = nome != null ? List.of(nome) : LIGACOES;
        HttpClientErrorException ultimo = null;
        for (String t : tentativas) {
            try {
                JsonNode lidas = get(URI_LISTA_SIMPLES, t);
                ligacao = t;
                return normalizarLigacoes(lidas, t);
            } catch (HttpClientErrorException e) {
                log.warn("GLPI recusou a lista de ligações {} ({})", t, e.getStatusCode());
                ultimo = e;
            }
        }
        log.warn("Nenhuma lista de ligações respondeu; periféricos ficam sem computador");
        return JSON.createArrayNode();
    }

    private String nomeDaLigacao() {
        if (ligacao == null) {
            try {
                ligacoes();
            } catch (RuntimeException e) {
                // sem a leitura, tenta gravar no nome do GLPI 11
            }
        }
        return ligacao != null ? ligacao : LIGACOES.get(0);
    }

    /** Asset_PeripheralAsset e Computer_Item no mesmo formato. */
    static JsonNode normalizarLigacoes(JsonNode lidas, String nome) {
        tools.jackson.databind.node.ArrayNode saida = JSON.createArrayNode();
        if (lidas == null || !lidas.isArray()) {
            return saida;
        }
        boolean glpi10 = nome.equals("Computer_Item");
        for (JsonNode l : lidas) {
            if (!l.isObject() || l.path("is_deleted").asInt(0) == 1) continue;
            tools.jackson.databind.node.ObjectNode n = saida.addObject();
            n.put("id", l.path("id").asInt(0));
            n.put("itemtype_asset", glpi10 ? "Computer" : l.path("itemtype_asset").asString(""));
            n.put("items_id_asset", l.path(glpi10 ? "computers_id" : "items_id_asset").asInt(0));
            n.put("itemtype_peripheral", l.path(glpi10 ? "itemtype" : "itemtype_peripheral").asString(""));
            n.put("items_id_peripheral", l.path(glpi10 ? "items_id" : "items_id_peripheral").asInt(0));
            n.put("is_dynamic", l.path("is_dynamic").asInt(0));
        }
        return saida;
    }

    private static String rotulo(String itemtype) {
        return switch (itemtype) {
            case "Monitor" -> "monitor";
            case "Peripheral" -> "periférico";
            case "Printer" -> "impressora";
            default -> itemtype;
        };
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
        } catch (HttpClientErrorException e) {
            if (semDireito(e)) {
                // já veio de uma sessão nova (comSessao): o perfil não tem o direito, e o cache não muda isso
                log.warn("GLPI negou a leitura de {} por falta de direito ({})", oQue, e.getStatusCode());
                throw new GlpiSemPermissaoDeLeituraException(oQue, e);
            }
            log.warn("GLPI falhou ao ler {} ({}); {}", oQue, e.getMessage(), origem(atual));
            return doCache(atual, e);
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

    /**
     * Repete a chamada uma única vez numa sessão nova quando o GLPI recusa a sessão (401) ou responde
     * ERROR_RIGHT_MISSING: o GLPI guarda os direitos do perfil na sessão ao abri-la, então um direito dado depois só
     * vale numa sessão nova. Se a segunda tentativa também falhar, o erro sobe.
     */
    private JsonNode comSessao(java.util.function.Function<String, JsonNode> chamada) {
        String token = sessao();
        try {
            return chamada.apply(token);
        } catch (HttpClientErrorException e) {
            if (semDireito(e)) {
                log.info("GLPI respondeu {} ({}); abrindo uma sessão nova para ler os direitos atuais do perfil",
                        SEM_PERMISSAO, e.getStatusCode());
            } else if (e.getStatusCode().value() == 401) {
                log.info("Sessão do GLPI recusada (401); abrindo uma nova");
            } else {
                throw e;
            }
            return chamada.apply(renovarSessao(token));
        }
    }

    private static boolean semDireito(HttpClientErrorException e) {
        return e.getResponseBodyAsString().contains(SEM_PERMISSAO);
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
