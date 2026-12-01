package br.com.vrinteriorpaulista.validator_infra.ti.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Grupos de software e nome normalizado do programa. Classe pura.
 * <p>
 * Grupos: app.ti.softwares-grupos, no formato {@code Grupo=padrão|padrão;Outro grupo=padrão}. Um padrão casa
 * quando aparece no nome a partir do início de uma palavra, sem diferenciar maiúsculas nem acentos ("VR" casa
 * "VRMaster" e "VR Concentrador", mas não "Driver"). Se mais de um grupo casar, vale o padrão mais longo (o mais
 * específico: "Microsoft Edge WebView2" ganha de "Microsoft Edge"); empate, a ordem da configuração. O resto vai
 * para {@value #OUTROS}.
 * <p>
 * {@value #COMPONENTES} (runtimes, redistribuíveis, SDKs, drivers, KBs), se o grupo existir na configuração, vem
 * antes dos padrões para as categorias de componente do sistema (system_component, update...) e para os nomes com
 * KB e número: o "Python 3.13.3 Core Interpreter" que o instalador registra como componente não é uma ferramenta de
 * desenvolvimento. Componentes fica oculto por padrão; Componentes e {@value #DRIVERS} ficam fora da contagem dos
 * "softwares que importam".
 */
public class ClassificadorSoftware {

    public static final String OUTROS = "Outros";
    public static final String COMPONENTES = "Componentes";
    public static final String DRIVERS = "Drivers";
    private static final Set<String> CATEGORIAS_COMPONENTE = Set.of("system", "system_component", "update", "security_update");
    /** KB5054156, "Update for (KB2504637)". */
    private static final Pattern KB = Pattern.compile("(?<![\\p{L}\\p{N}])KB\\d{6,8}(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE);

    /** Arquitetura entre parênteses ou solta: "(x64)", "(64-bit)", "amd64". */
    private static final Pattern ARQUITETURA = Pattern.compile(
            "\\((?:\\s|,|-|x64|x86|amd64|arm64|64|32|bits?)+\\)|(?<![\\p{L}\\p{N}])(?:x64|x86|amd64|arm64)(?![\\p{L}\\p{N}])",
            Pattern.CASE_INSENSITIVE);
    /** Versão no nome: 2.5.7, v8.0.6, 2.5.7-I602 (número solto, como "PostgreSQL 14" ou "2022", fica). */
    private static final Pattern VERSAO = Pattern.compile(
            "(?<![\\p{L}\\p{N}.])v?\\d+(?:\\.\\d+)+(?:[-_+][0-9A-Za-z.]+)?(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE);
    private static final Pattern SOBRAS = Pattern.compile("^[\\s\\-–,:;/]+|[\\s\\-–,:;/(]+$");

    private final List<Grupo> grupos;

    public ClassificadorSoftware(String configuracao) {
        this.grupos = lerGrupos(configuracao);
    }

    /** Nomes dos grupos na ordem de exibição, com Outros por último. */
    public List<String> nomesDosGrupos() {
        List<String> nomes = new ArrayList<>(grupos.stream().map(Grupo::nome).filter(n -> !n.equals(OUTROS)).toList());
        nomes.add(OUTROS);
        return nomes;
    }

    /** Os grupos que contam como "softwares que importam", na ordem da configuração: sem Componentes, Drivers e Outros. */
    public List<String> gruposQueImportam() {
        return nomesDosGrupos().stream().filter(ClassificadorSoftware::importa).filter(n -> !n.equals(OUTROS)).toList();
    }

    /** Componentes e Drivers não entram na contagem por grupo da ficha. */
    public static boolean importa(String grupo) {
        return !COMPONENTES.equals(grupo) && !DRIVERS.equals(grupo);
    }

    public String grupo(String nome, String categoria) {
        boolean temComponentes = grupos.stream().anyMatch(g -> g.nome().equals(COMPONENTES));
        if (temComponentes && ((categoria != null && CATEGORIAS_COMPONENTE.contains(categoria.toLowerCase(Locale.ROOT)))
                || (nome != null && KB.matcher(nome).find()))) {
            return COMPONENTES;
        }
        if (nome != null) {
            String alvo = semAcento(nome);
            Grupo melhor = null;
            int tamanho = 0;
            for (Grupo g : grupos) {
                for (Padrao p : g.padroes()) {
                    if (p.tamanho() > tamanho && p.regex().matcher(alvo).find()) {
                        melhor = g;
                        tamanho = p.tamanho();
                    }
                }
            }
            if (melhor != null) {
                return melhor.nome();
            }
        }
        return OUTROS;
    }

    /**
     * Nome do programa sem versão e sem arquitetura, com as maiúsculas originais: "OpenVPN 2.5.7-I602 amd64" vira
     * "OpenVPN"; "Microsoft Visual C++ 2013 Redistributable (x64) - 12.0.40664" vira "Microsoft Visual C++ 2013
     * Redistributable".
     */
    public static String nomePrograma(String nome) {
        if (nome == null) {
            return null;
        }
        String limpo = VERSAO.matcher(ARQUITETURA.matcher(nome).replaceAll(" ")).replaceAll(" ");
        limpo = limpo.replaceAll("\\(\\s*\\)", " ").replaceAll("\\s+", " ").trim();
        String antes;
        do {
            antes = limpo;
            limpo = SOBRAS.matcher(limpo).replaceAll("").trim();
        } while (!limpo.equals(antes));
        return limpo.isEmpty() ? nome.trim() : limpo;
    }

    /** Chave para juntar o mesmo programa: o nome do programa sem maiúsculas nem acentos. */
    public static String chavePrograma(String nome) {
        String programa = nomePrograma(nome);
        return programa == null ? null : semAcento(programa).toLowerCase(Locale.ROOT);
    }

    /**
     * Compara versões por partes numéricas ("10.0.2" > "9.12"); partes com letras comparam como texto. null é a
     * menor.
     */
    public static final Comparator<String> VERSOES = ClassificadorSoftware::compararVersoes;

    static int compararVersoes(String a, String b) {
        if (a == null || b == null) {
            return a == null ? (b == null ? 0 : -1) : 1;
        }
        List<String> pa = partes(a);
        List<String> pb = partes(b);
        for (int i = 0; i < Math.max(pa.size(), pb.size()); i++) {
            if (i >= pa.size()) return -1;
            if (i >= pb.size()) return 1;
            String x = pa.get(i);
            String y = pb.get(i);
            boolean nx = x.chars().allMatch(Character::isDigit);
            boolean ny = y.chars().allMatch(Character::isDigit);
            int c;
            if (nx && ny) {
                c = new java.math.BigInteger(x).compareTo(new java.math.BigInteger(y));
            } else if (nx != ny) {
                c = nx ? 1 : -1; // "1.0.1" > "1.0.beta"
            } else {
                c = x.compareToIgnoreCase(y);
            }
            if (c != 0) return c;
        }
        return 0;
    }

    private static List<String> partes(String versao) {
        List<String> partes = new ArrayList<>();
        Matcher m = Pattern.compile("\\d+|[A-Za-z]+").matcher(versao);
        while (m.find()) {
            partes.add(m.group());
        }
        return partes;
    }

    private static List<Grupo> lerGrupos(String configuracao) {
        List<Grupo> lidos = new ArrayList<>();
        if (configuracao == null) {
            return lidos;
        }
        for (String bloco : configuracao.split(";")) {
            int igual = bloco.indexOf('=');
            if (igual <= 0) continue;
            String nome = bloco.substring(0, igual).trim();
            if (nome.isEmpty()) continue;
            List<Padrao> padroes = new ArrayList<>();
            for (String p : bloco.substring(igual + 1).split("\\|")) {
                String padrao = semAcento(p.trim());
                if (padrao.isEmpty()) continue;
                padroes.add(new Padrao(Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(padrao),
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), padrao.length()));
            }
            lidos.add(new Grupo(nome, padroes));
        }
        return lidos;
    }

    static String semAcento(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** Nomes distintos dos grupos de uma coleção de softwares, na ordem de exibição. */
    public List<String> ordenar(Collection<String> nomes) {
        List<String> ordem = nomesDosGrupos();
        return nomes.stream().distinct()
                .sorted(Comparator.comparingInt((String n) -> ordem.indexOf(n) < 0 ? Integer.MAX_VALUE : ordem.indexOf(n)))
                .collect(Collectors.toList());
    }

    private record Grupo(String nome, List<Padrao> padroes) {}

    private record Padrao(Pattern regex, int tamanho) {}
}
