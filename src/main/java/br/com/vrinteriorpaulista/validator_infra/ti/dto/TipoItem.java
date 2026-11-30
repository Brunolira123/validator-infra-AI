package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.util.Arrays;
import java.util.Locale;

/**
 * Tipos de bem do GLPI que o portal lê e edita. {@link #slug()} é o que vai na URL (/api/ti/itens/{tipo}/...),
 * {@link #itemtype()} o nome no GLPI e nas tabelas do portal (ti.responsavel, ti.alteracao).
 */
public enum TipoItem {

    COMPUTADOR("computador", "Computer", "ComputerModel", "computermodels_id", "is_visible_computer"),
    MONITOR("monitor", "Monitor", "MonitorModel", "monitormodels_id", "is_visible_monitor"),
    PERIFERICO("periferico", "Peripheral", "PeripheralModel", "peripheralmodels_id", "is_visible_peripheral"),
    IMPRESSORA("impressora", "Printer", "PrinterModel", "printermodels_id", "is_visible_printer");

    private final String slug;
    private final String itemtype;
    private final String modeloItemtype;
    private final String campoModelo;
    private final String campoEstadoVisivel;

    TipoItem(String slug, String itemtype, String modeloItemtype, String campoModelo, String campoEstadoVisivel) {
        this.slug = slug;
        this.itemtype = itemtype;
        this.modeloItemtype = modeloItemtype;
        this.campoModelo = campoModelo;
        this.campoEstadoVisivel = campoEstadoVisivel;
    }

    public String slug() {
        return slug;
    }

    public String itemtype() {
        return itemtype;
    }

    /** Lista suspensa do modelo no GLPI (ex.: PeripheralModel). */
    public String modeloItemtype() {
        return modeloItemtype;
    }

    /** Campo do modelo no item (ex.: peripheralmodels_id). */
    public String campoModelo() {
        return campoModelo;
    }

    /** Campo do State que diz se o estado vale para este tipo (ex.: is_visible_peripheral). */
    public String campoEstadoVisivel() {
        return campoEstadoVisivel;
    }

    /** @throws IllegalArgumentException (400) para um slug desconhecido */
    public static TipoItem doSlug(String slug) {
        String s = slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(t -> t.slug.equals(s)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Tipo de item desconhecido: " + slug + ". Use computador, monitor, periferico ou impressora"));
    }

    /** @throws IllegalArgumentException (400) para um itemtype que o portal não trata */
    public static TipoItem doItemtype(String itemtype) {
        return Arrays.stream(values()).filter(t -> t.itemtype.equalsIgnoreCase(itemtype == null ? "" : itemtype.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("itemtype desconhecido: " + itemtype
                        + ". Use Computer, Monitor, Peripheral ou Printer"));
    }
}
