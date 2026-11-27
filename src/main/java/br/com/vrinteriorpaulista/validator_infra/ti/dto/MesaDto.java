package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Posição de um computador no mapa das mesas. Só existe no portal; nada disso vai para o GLPI.
 *
 * @param glpiId id do computador no GLPI
 */
public record MesaDto(@NotNull Integer glpiId, @NotNull Double x, @NotNull Double y) {
}
