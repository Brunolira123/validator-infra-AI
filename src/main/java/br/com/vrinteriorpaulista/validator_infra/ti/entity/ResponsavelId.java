package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import java.io.Serializable;

/** Chave de ti.responsavel: o tipo do item no GLPI (Computer, Monitor, Peripheral, Printer) e o id lá. */
public record ResponsavelId(String itemtype, Integer glpiId) implements Serializable {

    public static ResponsavelId computador(int glpiId) {
        return new ResponsavelId("Computer", glpiId);
    }
}
