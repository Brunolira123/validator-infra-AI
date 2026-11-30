package br.com.vrinteriorpaulista.validator_infra.ti.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Ruído e tipo dos periféricos que o agente do GLPI cria. Classe pura.
 * <p>
 * Ruído (app.ti.perifericos-ignorar): trechos do nome, sem maiúsculas nem acentos, casando a partir do início de
 * uma palavra ("MTP" casa "(MTP mode)", não "SMTP"). Só vale para o que o agente criou: um periférico cadastrado à
 * mão nunca fica oculto. Celular plugado no USB (MTP) nunca vira patrimônio.
 * <p>
 * Tipo pelo nome, quando o GLPI não tem peripheraltypes_id: webcam, headset, teclado, mouse, dock e leitor.
 */
public class ClassificadorPeriferico {

    public static final String TIPO_OUTRO = "Outro";

    private static final Pattern CELULAR_USB = padrao("MTP");

    /** Ordem importa: "Webcam" antes de "Headset" (webcam com microfone), "Dock" antes de "Leitor". */
    private static final Map<String, Pattern> TIPOS_POR_NOME = tipos();

    private static final Pattern SO_ZEROS = Pattern.compile("[\\s0]*");
    private static final java.util.Set<String> TIPOS_NOTEBOOK = java.util.Set.of("notebook", "laptop");

    private final List<Pattern> ignorar;
    private final List<Pattern> paineis;

    public ClassificadorPeriferico(Collection<String> ignorar) {
        this(ignorar, List.of());
    }

    /** @param paineis fabricantes de painel de notebook (app.ti.monitores.paineis-embutidos) */
    public ClassificadorPeriferico(Collection<String> ignorar, Collection<String> paineis) {
        this.ignorar = padroes(ignorar);
        this.paineis = padroes(paineis);
    }

    /**
     * Tela embutida do notebook: o agente cria um Monitor com o fabricante do painel (BOE, AUO, LG Display...) e
     * série vazia ou zerada. Só vale num computador do tipo Notebook (ou Laptop).
     */
    public boolean telaDoNotebook(String tipoComputador, String fabricante, String serie) {
        if (tipoComputador == null || fabricante == null || !serieNaoInformada(serie)
                || !TIPOS_NOTEBOOK.contains(tipoComputador.trim().toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        String alvo = ClassificadorSoftware.semAcento(fabricante);
        return paineis.stream().anyMatch(p -> p.matcher(alvo).find());
    }

    /** Série vazia ou só de zeros: o agente não conseguiu ler a do monitor. */
    public static boolean serieNaoInformada(String serie) {
        return serie == null || SO_ZEROS.matcher(serie).matches();
    }

    private static List<Pattern> padroes(Collection<String> trechos) {
        return trechos.stream().map(String::trim).filter(s -> !s.isEmpty()).map(ClassificadorPeriferico::padrao).toList();
    }

    /** Ruído do agente: some da lista (vai para ocultos), mas não é apagado. */
    public boolean oculto(String nome, boolean criadoPeloAgente) {
        if (!criadoPeloAgente || nome == null) {
            return false;
        }
        String alvo = ClassificadorSoftware.semAcento(nome);
        return ignorar.stream().anyMatch(p -> p.matcher(alvo).find());
    }

    /** Celular conectado por USB em modo MTP, criado pelo agente. */
    public static boolean celularUsb(String nome, boolean criadoPeloAgente) {
        return criadoPeloAgente && nome != null && CELULAR_USB.matcher(nome).find();
    }

    /** Tipo pelo nome; {@value #TIPO_OUTRO} se nada casar. */
    public static String tipoPorNome(String nome) {
        if (nome != null) {
            String alvo = ClassificadorSoftware.semAcento(nome);
            for (Map.Entry<String, Pattern> t : TIPOS_POR_NOME.entrySet()) {
                if (t.getValue().matcher(alvo).find()) return t.getKey();
            }
        }
        return TIPO_OUTRO;
    }

    private static Map<String, Pattern> tipos() {
        Map<String, Pattern> t = new LinkedHashMap<>();
        t.put("Webcam", alternativas("webcam", "web cam", "camera", "c920", "c270", "brio"));
        t.put("Headset", alternativas("headset", "headphone", "fone", "earphone", "airpods", "jabra", "plantronics"));
        t.put("Teclado", alternativas("keyboard", "teclado", "hid keyboard"));
        t.put("Mouse", alternativas("mouse", "trackball", "touchpad"));
        t.put("Dock", alternativas("dock", "docking", "port replicator", "wd19", "thunderbolt dock"));
        t.put("Leitor", alternativas("reader", "leitor", "scanner", "barcode", "codigo de barras", "biometric", "fingerprint"));
        return t;
    }

    private static Pattern alternativas(String... trechos) {
        String corpo = String.join("|", java.util.Arrays.stream(trechos).map(Pattern::quote).toList());
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + corpo + ")", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static Pattern padrao(String trecho) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(ClassificadorSoftware.semAcento(trecho)),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
