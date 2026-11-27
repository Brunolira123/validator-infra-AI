package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Bateria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Criptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.DiscoFisico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Hardware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.InterfaceRede;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Memoria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.PenteMemoria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Processador;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.SistemaOperacional;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.StatusCriptografia;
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

    private final ZoneId fusoGlpi;
    private final ZoneId fuso;
    private final Set<String> categoriasOcultas;

    /**
     * @param fusoGlpi          fuso em que o GLPI grava as datas (last_inventory_update); na instalação atual, UTC
     * @param fuso              fuso das datas devolvidas pelo portal
     * @param categoriasOcultas categorias de software escondidas por padrão (comparação sem maiúsculas)
     */
    public MapeadorGlpi(ZoneId fusoGlpi, ZoneId fuso, Collection<String> categoriasOcultas) {
        this.fusoGlpi = fusoGlpi;
        this.fuso = fuso;
        this.categoriasOcultas = categoriasOcultas.stream()
                .map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Ficha completa.
     *
     * @param daLista o computador como veio em GET /Computer (usado só se não houver ficha)
     * @param ficha   null quando a ficha não pôde ser lida
     */
    public EquipamentoGlpi mapear(JsonNode daLista, FichaGlpi ficha) {
        return ficha == null ? mapear(daLista, null, List.of(), null)
                : mapear(daLista, ficha.computador(), itens(ficha.sistemas()), ficha.antivirus());
    }

    /**
     * Item da lista: SO vem da chamada global (ver {@link #sistemasPorComputador}), sem antivírus.
     *
     * @param inventario GET /Computer/{id} completo; null quando não pôde ser lido
     * @param sistemas   linhas de Item_OperatingSystem deste computador
     */
    public EquipamentoGlpi mapearNaLista(JsonNode daLista, JsonNode inventario, List<JsonNode> sistemas) {
        return mapear(daLista, inventario, sistemas, null);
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

    private EquipamentoGlpi mapear(JsonNode daLista, JsonNode inventario, List<JsonNode> sistemas, JsonNode antivirus) {
        JsonNode c = inventario != null ? inventario : daLista;
        String atribuido = texto(c, "users_id");
        String logado = usuarioLogado(texto(c, "contact"));
        String usuario = atribuido != null ? atribuido : logado;
        OrigemUsuario origem = atribuido != null ? OrigemUsuario.GLPI : logado != null ? OrigemUsuario.LOGADO : null;

        boolean comFicha = inventario != null;
        return new EquipamentoGlpi(
                c.path("id").asInt(0),
                texto(c, "name"),
                texto(c, "computertypes_id"),
                texto(c, "manufacturers_id"),
                texto(c, "computermodels_id"),
                texto(c, "serial"),
                texto(c, "otherserial"),
                usuario,
                origem,
                texto(c, "locations_id"),
                doGlpi(dataHora(c, "last_inventory_update")),
                // last_boot vem do agente, já no horário local da máquina
                dataHora(c, "last_boot"),
                comFicha ? hardware(c.path("_devices")) : null,
                comFicha ? volumes(c.path("_disks")) : List.of(),
                sistemaOperacional(sistemas),
                antivirus(antivirus),
                comFicha ? rede(c.path("_networkports")) : List.of(),
                comFicha ? aquisicao(c.path("_infocoms")) : null,
                comFicha ? softwares(c.path("_softwares")) : null);
    }

    public boolean oculto(Software software) {
        return software.categoria() != null && categoriasOcultas.contains(software.categoria().toLowerCase(Locale.ROOT));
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

    private Hardware hardware(JsonNode devices) {
        List<JsonNode> cpus = itens(devices.path("Item_DeviceProcessor"));
        Processador processador = cpus.isEmpty() ? null : new Processador(
                texto(cpus.get(0), "deviceprocessors_id"),
                inteiro(cpus.get(0), "nbcores"),
                inteiro(cpus.get(0), "frequency"));

        List<PenteMemoria> pentes = itens(devices.path("Item_DeviceMemory")).stream()
                .map(m -> new PenteMemoria(texto(m, "devicememories_id"), inteiro(m, "size")))
                .toList();
        Integer totalMb = pentes.isEmpty() ? null
                : pentes.stream().map(PenteMemoria::tamanhoMb).filter(t -> t != null).mapToInt(Integer::intValue).sum();

        List<DiscoFisico> discos = itens(devices.path("Item_DeviceHardDrive")).stream()
                .map(d -> new DiscoFisico(texto(d, "deviceharddrives_id"), inteiro(d, "capacity")))
                .toList();

        List<JsonNode> baterias = itens(devices.path("Item_DeviceBattery"));
        Bateria bateria = baterias.isEmpty() ? null : new Bateria(
                texto(baterias.get(0), "devicebatteries_id"),
                data(baterias.get(0), "manufacturing_date"),
                inteiro(baterias.get(0), "real_capacity"));

        return new Hardware(processador, new Memoria(totalMb, pentes), discos, bateria);
    }

    // ---- Discos ----

    private List<Volume> volumes(JsonNode disks) {
        List<Volume> volumes = new ArrayList<>();
        for (JsonNode item : itens(disks)) {
            JsonNode d = item.path("name").isObject() ? item.path("name") : item;
            String ponto = texto(d, "mountpoint");
            String fs = texto(d, "filesystems_id") != null ? texto(d, "filesystems_id") : texto(d, "fsname");
            Long total = longo(d, "totalsize");
            Long livre = longo(d, "freesize");
            Integer uso = null;
            if (total != null && total > 0 && livre != null) {
                uso = (int) Math.round(100.0 * (total - Math.min(livre, total)) / total);
            }
            boolean monitorado = uso != null && pontoDeMontagemReal(ponto)
                    && (fs == null || !FS_IGNORADOS.contains(fs.toLowerCase(Locale.ROOT)));
            volumes.add(new Volume(texto(d, "name"), ponto, fs, total, livre, uso, monitorado, criptografia(d)));
        }
        return volumes;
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
                interfaces.add(new InterfaceRede(nome, tipo, texto(p, "mac"), ips(p.path("NetworkName"))));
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

    private static Aquisicao aquisicao(JsonNode infocoms) {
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

    private static List<Software> softwares(JsonNode lista) {
        Set<Software> unicos = new LinkedHashSet<>();
        for (JsonNode s : itens(lista)) {
            String nome = texto(s, "softwares_id");
            if (nome == null) continue;
            unicos.add(new Software(nome, texto(s, "softwareversions_id"), texto(s, "softwarecategories_id")));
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
