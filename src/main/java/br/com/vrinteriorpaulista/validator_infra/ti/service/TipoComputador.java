package br.com.vrinteriorpaulista.validator_infra.ti.service;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tipo do computador (computertypes_id). Quando o agente coleta um notebook encaixado na dock, o GLPI grava o tipo do
 * acessório ("Docking Station", "Port Replicator", "Expansion Chassis"...): esses tipos, listados em
 * app.ti.computador-tipos-notebook, viram "Notebook", e o que veio do GLPI fica em tipoOriginal. Comparação sem
 * maiúsculas e sem acentos. Classe pura.
 */
public final class TipoComputador {

    public static final String NOTEBOOK = "Notebook";
    public static final List<String> PADRAO = List.of("Docking Station", "Port Replicator", "Expansion Chassis");

    /**
     * @param tipo         o tipo que o portal usa
     * @param tipoOriginal o que veio do GLPI, só quando foi trocado; senão null
     */
    public record Tipo(String tipo, String tipoOriginal) {}

    private final Set<String> tiposNotebook;

    public TipoComputador(Collection<String> tiposNotebook) {
        this.tiposNotebook = tiposNotebook.stream()
                .map(TipoComputador::normal)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Com a lista padrão (Docking Station, Port Replicator, Expansion Chassis). */
    public static TipoComputador padrao() {
        return new TipoComputador(PADRAO);
    }

    public Tipo tipo(String doGlpi) {
        if (doGlpi != null && tiposNotebook.contains(normal(doGlpi))) {
            return new Tipo(NOTEBOOK, doGlpi.trim());
        }
        return new Tipo(doGlpi, null);
    }

    private static String normal(String s) {
        return ClassificadorSoftware.semAcento(s.trim()).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
