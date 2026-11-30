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

    private final List<Pattern> ignorar;

    public ClassificadorPeriferico(Collection<String> ignorar) {
        this.ignorar = ignorar.stream().map(String::trim).filter(s -> !s.isEmpty()).map(ClassificadorPeriferico::padrao).toList();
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
