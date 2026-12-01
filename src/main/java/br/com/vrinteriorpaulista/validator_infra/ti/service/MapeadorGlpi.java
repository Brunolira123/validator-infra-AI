package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Bateria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Criptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.DiscoFisico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Firmware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Hardware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.InterfaceRede;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Memoria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Monitor;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.PenteMemoria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.PlacaVideo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Processador;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.SistemaOperacional;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.StatusCriptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.TipoDisco;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemUsuario;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Traduz o JSON do GLPI (com expand_dropdowns=true) para o contrato do portal. Classe pura, sem I/O.
 * <p>
 * Convenções do GLPI conferidas na amostra: dropdown vazio vem como 0 (número) e preenchido como texto; _disks vem
 * como [{ "name": { ... } }] com tamanhos em MB; cada tipo em _devices é um objeto indexado por id; _networkports
 * vem agrupado por tipo; _infocoms vem [] quando não há dados de compra.
 */
public class MapeadorGlpi {

    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Letra de unidade (C: ou C:\) ou caminho Unix. */
    private static final Pattern LETRA_UNIDADE = Pattern.compile("^[A-Za-z]:\\\\?$");
    /** Sistemas de arquivos que não enchem de verdade (mídia óptica, memória, imagens de pacote). */
    private static final Set<String> FS_IGNORADOS = Set.of("cdfs", "udf", "iso9660", "squashfs", "tmpfs", "devtmpfs", "overlay");
    /** Interfaces virtuais: VPN, adaptadores do Hyper-V, loopback e similares. */
    private static final Pattern REDE_VIRTUAL = Pattern.compile(
            "openvpn|tap-windows|\\btap\\b|hyper-v|vethernet|loopback|wan miniport|virtualbox|vmware|wintun",
            Pattern.CASE_INSENSITIVE);

    /** .../Computer/12 no href dos links do GLPI. */
    private static final Pattern ID_NO_LINK = Pattern.compile("/Computer/(\\d+)$");
    private static final Pattern ID_FIRMWARE_NO_LINK = Pattern.compile("/DeviceFirmware/(\\d+)$");
    /** Adaptadores de vídeo que não são placa de verdade. */
    private static final Pattern VIDEO_VIRTUAL = Pattern.compile(
            "virtual|remote display|basic display|mirror|parsec|idd|displaylink usb|spacedesk", Pattern.CASE_INSENSITIVE);
    /** Unidade de nuvem montada como letra (o tamanho mostrado é o do disco local onde fica o cache). */
    private static final Pattern NUVEM = Pattern.compile("google ?drive|googledrivefs", Pattern.CASE_INSENSITIVE);
    /** Modelos de SSD: tecnologia no nome ou linhas conhecidas (Kingston A400/NV, Samsung EVO, Crucial MX/BX...). */
    private static final Pattern SSD = Pattern.compile(
            "ssd|nvme|solid state|m\\.2|\\bsa400|\\bsnv|\\bskc|\\bsuv|\\bsedc|\\bkc\\d{3,4}|\\bevo\\b|\\bmz-|\\bsdssd|\\bwds\\d"
                    + "|\\bct\\d+(mx|bx|p\\d)|\\bmx500|\\bbx500|\\bpm9|\\bpc sn|\\bsn\\d{3}|optane|\\bthnsn|\\bkxg|\\bbc\\d{3}",
            Pattern.CASE_INSENSITIVE);
    /** Modelos de HDD: Seagate ST..DM/LM, WD..EZ, Toshiba MQ/DT, HGST, "Barracuda". */
    private static final Pattern HDD = Pattern.compile(
            "\\bhdd\\b|\\bst\\d+(dm|lm|vx|nm|nx)|\\bwd\\d+[a-z]{2}|\\bhts\\d|\\bhgst|\\bmq0\\d|\\bdt01|barracuda|\\bwd (blue|black|red|purple) \\d+ ?tb",
            Pattern.CASE_INSENSITIVE);

    private final ZoneId fusoGlpi;
    private final ZoneId fuso;
    private final Set<String> categoriasOcultas;
    private final ClassificadorSoftware classificador;
    private final TipoComputador tipoComputador;

    /**
     * @param fusoGlpi          fuso em que o GLPI grava as datas (last_inventory_update); na instalação atual, UTC
     * @param fuso              fuso das datas devolvidas pelo portal
     * @param categoriasOcultas categorias de software escondidas por padrão (comparação sem maiúsculas)
     */
    public MapeadorGlpi(ZoneId fusoGlpi, ZoneId fuso, Collection<String> categoriasOcultas,
                        ClassificadorSoftware classificador) {
        this(fusoGlpi, fuso, categoriasOcultas, classificador, TipoComputador.padrao());
    }

    /** @param tipoComputador tipos de dock que viram Notebook (app.ti.computador-tipos-notebook) */
    public MapeadorGlpi(ZoneId fusoGlpi, ZoneId fuso, Collection<String> categoriasOcultas,
                        ClassificadorSoftware classificador, TipoComputador tipoComputador) {
        this.fusoGlpi = fusoGlpi;
        this.fuso = fuso;
        this.categoriasOcultas = categoriasOcultas.stream()
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.classificador = classificador;
        this.tipoComputador = tipoComputador;
    }

    public ClassificadorSoftware classificador() {
        return classificador;
    }

    public EquipamentoGlpi mapear(JsonNode daLista, FichaGlpi ficha) {
        return mapear(daLista, ficha, Map.of());
    }

    /**
     * Ficha completa.
     *
     * @param daLista   o computador como veio em GET /Computer (usado só se não houver ficha)
     * @param ficha     null quando a ficha não pôde ser lida
     * @param firmwares modelos de firmware por id (ver {@link #firmwaresPorId}), para a versão e a data da BIOS
     */
    public EquipamentoGlpi mapear(JsonNode daLista, FichaGlpi ficha, Map<Integer, JsonNode> firmwares) {
        return ficha == null ? mapear(daLista, null, List.of(), null, firmwares)
                : mapear(daLista, ficha.computador(), itens(ficha.sistemas()), ficha.antivirus(), firmwares);
    }

    public EquipamentoGlpi mapearNaLista(JsonNode daLista, JsonNode inventario, List<JsonNode> sistemas) {
        return mapearNaLista(daLista, inventario, sistemas, Map.of());
    }

    /**
     * Item da lista: SO vem da chamada global (ver {@link #sistemasPorComputador}), sem antivírus.
     *
     * @param inventario GET /Computer/{id} completo; null quando não pôde ser lido
     * @param sistemas   linhas de Item_OperatingSystem deste computador
     */
    public EquipamentoGlpi mapearNaLista(JsonNode daLista, JsonNode inventario, List<JsonNode> sistemas,
                                         Map<Integer, JsonNode> firmwares) {
        return mapear(daLista, inventario, sistemas, null, firmwares);
    }

    /** Resultado de GET /DeviceFirmware indexado por id. */
    public static Map<Integer, JsonNode> firmwaresPorId(JsonNode lote) {
        Map<Integer, JsonNode> porId = new HashMap<>();
        for (JsonNode f : itens(lote)) {
            int id = f.path("id").asInt(0);
            if (id > 0) porId.put(id, f);
        }
        return porId;
    }

    /**
     * Agrupa o resultado de GET /Item_OperatingSystem por id do computador. Com expand_dropdowns, items_id traz o
     * nome do computador (que pode se repetir), então o id sai do link rel=Computer; items_id numérico também vale.
     */
    public static Map<Integer, List<JsonNode>> sistemasPorComputador(JsonNode lote) {
        Map<Integer, List<JsonNode>> porId = new HashMap<>();
        for (JsonNode so : itens(lote)) {
            if (!"Computer".equals(texto(so, "itemtype"))) continue;
            Integer id = idDoComputador(so);
            if (id != null) {
                porId.computeIfAbsent(id, k -> new ArrayList<>()).add(so);
            }
        }
        return porId;
    }

    private static Integer idDoComputador(JsonNode so) {
        JsonNode items = so.get("items_id");
        if (items != null && items.isIntegralNumber() && items.asInt(0) > 0) {
            return items.asInt(0);
        }
        for (JsonNode link : itens(so.path("links"))) {
            if (!"Computer".equals(texto(link, "rel"))) continue;
            Matcher m = ID_NO_LINK.matcher(link.path("href").asString(""));
            if (m.find()) {
                return Integer.valueOf(m.group(1));
            }
        }
        return null;
    }

    private EquipamentoGlpi mapear(JsonNode daLista, JsonNode inventario, List<JsonNode> sistemas, JsonNode antivirus,
                                   Map<Integer, JsonNode> firmwares) {
        JsonNode c = inventario != null ? inventario : daLista;
        String atribuido = texto(c, "users_id");
        String logado = usuarioLogado(texto(c, "contact"));
        String usuario = atribuido != null ? atribuido : logado;
        OrigemUsuario origem = atribuido != null ? OrigemUsuario.GLPI : logado != null ? OrigemUsuario.LOGADO : null;

        TipoComputador.Tipo tipo = tipoComputador.tipo(texto(c, "computertypes_id"));
        boolean comFicha = inventario != null;
        return new EquipamentoGlpi(
                c.path("id").asInt(0),
                texto(c, "name"),
                tipo.tipo(),
                tipo.tipoOriginal(),
                texto(c, "manufacturers_id"),
                texto(c, "computermodels_id"),
                texto(c, "serial"),
                texto(c, "otherserial"),
                texto(c, "states_id"),
                usuario,
                origem,
                logado,
                texto(c, "locations_id"),
                doGlpi(dataHora(c, "last_inventory_update")),
                // last_boot vem do agente, já no horário local da máquina
                dataHora(c, "last_boot"),
                comFicha ? hardware(c.path("_devices"), c.path("_connections"), firmwares) : null,
                comFicha ? volumes(c.path("_disks")) : List.of(),
                sistemaOperacional(sistemas),
                antivirus(antivirus),
                comFicha ? rede(c.path("_networkports")) : List.of(),
                comFicha ? aquisicao(c.path("_infocoms")) : null,
                comFicha ? softwares(c.path("_softwares")) : null,
                comFicha ? HistoricoGlpi.eventos(c.path("_logs"), c.path("_devices"), fusoGlpi, fuso) : List.of());
    }

    /** Fora da ficha e da busca por padrão: as categorias de sistema e o grupo Componentes (runtimes, drivers, KBs). */
    public boolean oculto(Software software) {
        return ClassificadorSoftware.COMPONENTES.equals(software.grupo())
                || software.categoria() != null && categoriasOcultas.contains(software.categoria().toLowerCase(Locale.ROOT));
    }

    // ---- Usuário ----

    /** "joao@DESKTOP-X" -> "joao". */
    static String usuarioLogado(String contato) {
        if (contato == null) {
            return null;
        }
        int arroba = contato.indexOf('@');
        String usuario = (arroba >= 0 ? contato.substring(0, arroba) : contato).trim();
        return usuario.isEmpty() ? null : usuario;
    }

    // ---- Hardware ----

    private Hardware hardware(JsonNode devices, JsonNode conexoes, Map<Integer, JsonNode> firmwares) {
        List<JsonNode> cpus = itens(devices.path("Item_DeviceProcessor"));
        Processador processador = cpus.isEmpty() ? null : new Processador(
                texto(cpus.get(0), "deviceprocessors_id"),
                modeloCurto(texto(cpus.get(0), "deviceprocessors_id")),
                inteiro(cpus.get(0), "nbcores"),
                inteiro(cpus.get(0), "frequency"));

        List<PenteMemoria> pentes = itens(devices.path("Item_DeviceMemory")).stream()
                .map(m -> new PenteMemoria(texto(m, "devicememories_id"), inteiro(m, "size")))
                .toList();
        Integer totalMb = pentes.isEmpty() ? null
                : pentes.stream().map(PenteMemoria::tamanhoMb).filter(t -> t != null).mapToInt(Integer::intValue).sum();

        List<DiscoFisico> discos = itens(devices.path("Item_DeviceHardDrive")).stream()
                .map(d -> new DiscoFisico(texto(d, "deviceharddrives_id"), inteiro(d, "capacity"),
                        tipoDisco(texto(d, "deviceharddrives_id"))))
                .toList();

        List<JsonNode> baterias = itens(devices.path("Item_DeviceBattery"));
        Bateria bateria = baterias.isEmpty() ? null : new Bateria(
                texto(baterias.get(0), "devicebatteries_id"),
                data(baterias.get(0), "manufacturing_date"),
                inteiro(baterias.get(0), "real_capacity"));

        List<PlacaVideo> placas = itens(devices.path("Item_DeviceGraphicCard")).stream()
                .filter(g -> texto(g, "devicegraphiccards_id") != null
                        && !VIDEO_VIRTUAL.matcher(texto(g, "devicegraphiccards_id")).find())
                .map(g -> new PlacaVideo(texto(g, "devicegraphiccards_id"), positivo(inteiro(g, "memory"))))
                .toList();

        return new Hardware(processador, new Memoria(totalMb, pentes), discos, bateria, placas,
                firmware(devices, firmwares), monitores(conexoes));
    }

    /**
     * "Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz" → "Core i5-8265U"; "AMD Ryzen 5 5500U with Radeon Graphics" →
     * "Ryzen 5 5500U"; "AMD Ryzen 5 3600 6-Core Processor" → "Ryzen 5 3600". Tira fabricante, (R), (TM), "CPU",
     * "Processor", "nª Gen", "@ x GHz" e a GPU integrada da AMD. Se não sobrar nada, devolve o modelo como veio.
     */
    static String modeloCurto(String modelo) {
        if (modelo == null || modelo.isBlank()) {
            return null;
        }
        String s = modelo;
        for (Pattern p : CPU_RUIDO) {
            s = p.matcher(s).replaceAll(" ");
        }
        s = s.replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? modelo.trim() : s;
    }

    private static final List<Pattern> CPU_RUIDO = Stream.of(
                    "\\((?:R|TM|C)\\)|[®™©]",
                    "@\\s*[\\d.,]+\\s*[GM]Hz",
                    "\\b\\d+(?:st|nd|rd|th)\\s+Gen(?:eration)?\\b",
                    "\\b(?:with|w/)\\s+Radeon\\b.*$",
                    ",?\\s*\\d+\\s+COMPUTE\\s+CORES\\b.*$",
                    "\\b\\d+-Core\\b",
                    "\\b(?:Mobile Processor|Processor|CPU|APU)\\b",
                    "\\b(?:Intel|AMD|GenuineIntel|AuthenticAMD)\\b")
            .map(r -> Pattern.compile(r, Pattern.CASE_INSENSITIVE))
            .toList();

    /** SSD ou HDD pelo modelo; null quando o modelo não diz (ex.: "ST500" sem a linha). */
    static TipoDisco tipoDisco(String modelo) {
        if (modelo == null) {
            return null;
        }
        if (SSD.matcher(modelo).find()) {
            return TipoDisco.SSD;
        }
        return HDD.matcher(modelo).find() ? TipoDisco.HDD : null;
    }

    /** Item_DeviceFirmware só tem o nome; versão e data vêm do modelo (DeviceFirmware), achado pelo link. */
    private static Firmware firmware(JsonNode devices, Map<Integer, JsonNode> firmwares) {
        List<JsonNode> itens = itens(devices.path("Item_DeviceFirmware"));
        if (itens.isEmpty()) {
            return null;
        }
        JsonNode item = itens.get(0);
        JsonNode modelo = null;
        for (JsonNode link : itens(item.path("links"))) {
            if (!"DeviceFirmware".equals(texto(link, "rel"))) continue;
            Matcher m = ID_FIRMWARE_NO_LINK.matcher(link.path("href").asString(""));
            if (m.find()) modelo = firmwares.get(Integer.valueOf(m.group(1)));
        }
        String nome = texto(item, "devicefirmwares_id");
        if (modelo == null) {
            return new Firmware(nome, null, null, null);
        }
        return new Firmware(nome != null ? nome : texto(modelo, "designation"), texto(modelo, "manufacturers_id"),
                texto(modelo, "version"), data(modelo, "date"));
    }

    /**
     * Monitores de with_connections: _connections.Monitor[] com as colunas de glpi_monitors (sem expand_dropdowns,
     * então o fabricante só entra se vier como texto).
     */
    private static List<Monitor> monitores(JsonNode conexoes) {
        List<Monitor> monitores = new ArrayList<>();
        for (JsonNode m : itens(conexoes.path("Monitor"))) {
            if (!m.isObject() || m.path("is_deleted").asInt(0) == 1) continue;
            JsonNode fabricante = m.get("manufacturers_id");
            BigDecimal polegadas = decimal(m, "size");
            monitores.add(new Monitor(texto(m, "name"),
                    fabricante != null && fabricante.isString() ? texto(m, "manufacturers_id") : null,
                    polegadas != null && polegadas.signum() > 0 ? polegadas.stripTrailingZeros() : null));
        }
        return monitores;
    }

    private static Integer positivo(Integer valor) {
        return valor != null && valor > 0 ? valor : null;
    }

    // ---- Discos ----

    private List<Volume> volumes(JsonNode disks) {
        List<Volume> volumes = new ArrayList<>();
        for (JsonNode item : itens(disks)) {
            JsonNode d = item.path("name").isObject() ? item.path("name") : item;
            String ponto = texto(d, "mountpoint");
            String fs = texto(d, "filesystems_id") != null ? texto(d, "filesystems_id") : texto(d, "fsname");
            Long total = longo(d, "totalsize");
            if (total == null || total <= 0) continue; // o GLPI às vezes repete a unidade de nuvem com 0 MB
            Long livre = longo(d, "freesize");
            boolean nuvem = Stream.of(texto(d, "name"), texto(d, "device"), texto(d, "fsname"))
                    .anyMatch(t -> t != null && NUVEM.matcher(t).find());
            Integer uso = null;
            if (total != null && total > 0 && livre != null) {
                uso = (int) Math.round(100.0 * (total - Math.min(livre, total)) / total);
            }
            boolean monitorado = uso != null && !nuvem && pontoDeMontagemReal(ponto) && total >= VOLUME_MINIMO_MB
                    && (fs == null || !FS_IGNORADOS.contains(fs.toLowerCase(Locale.ROOT)));
            volumes.add(new Volume(texto(d, "name"), ponto, fs, total, livre, uso, monitorado, nuvem, criptografia(d)));
        }
        return volumes;
    }

    /** Partição menor que 2 GB é de sistema (EFI, recuperação, OEM), mesmo com letra. */
    static final long VOLUME_MINIMO_MB = 2048;

    /** Os da ficha: monitorados e de nuvem. */
    public static boolean volumeDaFicha(Volume v) {
        return v.monitorado() || v.nuvem();
    }

    private static boolean pontoDeMontagemReal(String ponto) {
        if (ponto == null) {
            return false;
        }
        if (LETRA_UNIDADE.matcher(ponto).matches()) {
            return true;
        }
        return ponto.startsWith("/") && !ponto.startsWith("/snap/") && !ponto.equals("/boot/efi");
    }

    /** encryption_status do GLPI: 0 = não, 1 = sim, 2 = parcial. */
    private static Criptografia criptografia(JsonNode d) {
        Integer status = inteiro(d, "encryption_status");
        StatusCriptografia s = status == null || status == 0 ? StatusCriptografia.NAO_CRIPTOGRAFADO
                : status == 2 ? StatusCriptografia.PARCIAL : StatusCriptografia.CRIPTOGRAFADO;
        if (s == StatusCriptografia.NAO_CRIPTOGRAFADO) {
            // O GLPI às vezes mantém a ferramenta numa partição não criptografada (ex.: BitLocker na DELLSUPPORT)
            return new Criptografia(s, null, null);
        }
        return new Criptografia(s, texto(d, "encryption_tool"), texto(d, "encryption_algorithm"));
    }

    // ---- Sistema operacional e antivírus ----

    private SistemaOperacional sistemaOperacional(List<JsonNode> sistemas) {
        for (JsonNode so : sistemas) {
            if (so.path("is_deleted").asInt(0) == 1) continue;
            // license_number/licenseid (chave do Windows) ficam de fora de propósito
            return new SistemaOperacional(
                    texto(so, "operatingsystems_id"),
                    texto(so, "operatingsystemversions_id"),
                    texto(so, "operatingsystemeditions_id"),
                    texto(so, "operatingsystemservicepacks_id"),
                    texto(so, "operatingsystemarchitectures_id"),
                    texto(so, "operatingsystemkernelversions_id"),
                    data(so, "install_date"));
        }
        return null;
    }

    private List<Antivirus> antivirus(JsonNode lista) {
        return itens(lista).stream()
                .filter(a -> a.path("is_deleted").asInt(0) != 1)
                .map(a -> new Antivirus(
                        texto(a, "name"),
                        texto(a, "manufacturers_id"),
                        texto(a, "antivirus_version"),
                        texto(a, "signature_version"),
                        booleano(a, "is_active"),
                        booleano(a, "is_uptodate"),
                        data(a, "date_expiration")))
                .toList();
    }

    // ---- Rede ----

    private List<InterfaceRede> rede(JsonNode portas) {
        List<InterfaceRede> interfaces = new ArrayList<>();
        if (!portas.isObject()) {
            return interfaces;
        }
        for (Map.Entry<String, JsonNode> grupo : portas.properties()) {
            String tipo = grupo.getKey().replaceFirst("^NetworkPort", "");
            if (tipo.equals("Local")) continue; // loopback
            for (JsonNode p : itens(grupo.getValue())) {
                String nome = texto(p, "name");
                if (nome != null && REDE_VIRTUAL.matcher(nome).find()) continue;
                List<String> ips = ips(p.path("NetworkName"));
                if (ips.isEmpty()) continue;
                interfaces.add(new InterfaceRede(nome, tipo, texto(p, "mac"),
                        ips.stream().filter(ip -> !ip.contains(":")).toList(),
                        ips.stream().filter(ip -> ip.contains(":")).toList()));
            }
        }
        return interfaces;
    }

    /** IPv4 primeiro; endereços link-local (fe80::) ficam de fora. */
    private static List<String> ips(JsonNode nomesDeRede) {
        List<JsonNode> nomes = nomesDeRede.isArray() ? itens(nomesDeRede)
                : nomesDeRede.isObject() ? List.of(nomesDeRede) : List.of();
        Set<String> ips = new LinkedHashSet<>();
        for (JsonNode nome : nomes) {
            for (JsonNode ip : itens(nome.path("IPAddress"))) {
                String endereco = texto(ip, "name");
                if (endereco != null && !endereco.toLowerCase(Locale.ROOT).startsWith("fe80")) {
                    ips.add(endereco);
                }
            }
        }
        return ips.stream().sorted(Comparator.comparing((String ip) -> ip.contains(":"))).toList();
    }

    // ---- Patrimônio ----

    static Aquisicao aquisicao(JsonNode infocoms) {
        JsonNode inf = infocoms.isArray() ? (infocoms.isEmpty() ? null : infocoms.get(0))
                : infocoms.isObject() && !infocoms.isEmpty() ? infocoms : null;
        if (inf == null) {
            return new Aquisicao(null, null, null, null, null, null, false, null);
        }
        LocalDate inicio = data(inf, "warranty_date");
        Integer meses = inteiro(inf, "warranty_duration");
        boolean vitalicia = meses != null && meses == -1;
        boolean comPrazo = meses != null && meses > 0;
        BigDecimal valor = decimal(inf, "value");
        return new Aquisicao(
                data(inf, "buy_date"),
                texto(inf, "suppliers_id"),
                texto(inf, "bill"),
                valor != null && valor.signum() != 0 ? valor : null,
                inicio,
                comPrazo ? meses : null,
                vitalicia,
                inicio != null && comPrazo ? inicio.plusMonths(meses) : null);
    }

    // ---- Softwares ----

    private List<Software> softwares(JsonNode lista) {
        Set<Software> unicos = new LinkedHashSet<>();
        for (JsonNode s : itens(lista)) {
            String nome = texto(s, "softwares_id");
            if (nome == null) continue;
            String categoria = texto(s, "softwarecategories_id");
            unicos.add(new Software(nome, texto(s, "softwareversions_id"), categoria, classificador.grupo(nome, categoria)));
        }
        return unicos.stream()
                .sorted(Comparator.comparing(Software::nome, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(s -> s.versao() == null ? "" : s.versao()))
                .toList();
    }

    // ---- Leitura do JSON ----

    /** Elementos de um array ou valores de um objeto indexado por id; vazio para qualquer outra coisa. */
    static List<JsonNode> itens(JsonNode no) {
        if (no == null || !(no.isArray() || no.isObject())) {
            return List.of();
        }
        return new ArrayList<>(no.values());
    }

    /** Texto aparado; dropdown vazio (0), null e "" viram null. */
    static String texto(JsonNode no, String campo) {
        JsonNode v = no.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isString()) {
            String s = v.stringValue().trim();
            return s.isEmpty() ? null : s;
        }
        if (v.isNumber()) {
            return v.asLong(0) == 0 && v.asDouble(0) == 0 ? null : v.asString();
        }
        return null;
    }

    static Integer inteiro(JsonNode no, String campo) {
        Long l = longo(no, campo);
        return l != null ? Math.toIntExact(l) : null;
    }

    static Long longo(JsonNode no, String campo) {
        JsonNode v = no.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        if (v.isNumber()) {
            return v.asLong(0);
        }
        if (v.isString()) {
            try {
                return Long.parseLong(v.stringValue().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static Boolean booleano(JsonNode no, String campo) {
        Long l = longo(no, campo);
        return l != null ? l != 0 : null;
    }

    private static BigDecimal decimal(JsonNode no, String campo) {
        JsonNode v = no.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        try {
            return v.isNumber() ? v.decimalValue() : new BigDecimal(v.asString("").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static LocalDateTime dataHora(JsonNode no, String campo) {
        String s = texto(no, campo);
        if (s == null || s.startsWith("0000")) {
            return null;
        }
        try {
            return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s, DATA_HORA);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static LocalDate data(JsonNode no, String campo) {
        String s = texto(no, campo);
        if (s == null || s.length() < 10 || s.startsWith("0000")) {
            return null;
        }
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private LocalDateTime doGlpi(LocalDateTime noFusoDoGlpi) {
        return noFusoDoGlpi == null ? null
                : noFusoDoGlpi.atZone(fusoGlpi).withZoneSameInstant(fuso).toLocalDateTime();
    }
}
