package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Departamento (até a 1.13, sala), com o retângulo em % da planta como as mesas: (x, y) é o canto superior esquerdo.
 *
 * @param id  ignorado no POST e no PUT
 * @param cor hexadecimal #RRGGBB; opcional
 */
public record DepartamentoDto(
        Long id,
        @NotBlank @Size(max = 80) String nome,
        @NotNull @DecimalMin("0") @DecimalMax("100") Double x,
        @NotNull @DecimalMin("0") @DecimalMax("100") Double y,
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") Double largura,
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("100") Double altura,
        @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "use o formato #RRGGBB") String cor
) {
}
