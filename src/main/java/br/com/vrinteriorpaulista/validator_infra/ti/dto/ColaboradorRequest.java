package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * POST de /api/ti/colaboradores. O PUT (1.14.1) lê o corpo cru: o cadastro atual com os campos presentes por cima
 * (ausente não muda, null apaga) e depois valida com estas mesmas regras.
 *
 * @param vinculo   CLT, PJ, ESTAGIO ou OUTRO
 * @param documento CPF ou CNPJ, com ou sem pontuação, com os dígitos verificadores conferidos
 * @param ativo     null = true; para desligar com itens, use POST /{id}/desligar
 */
public record ColaboradorRequest(
        @NotBlank @Size(max = 120) String nome,
        @Size(max = 100) String cargo,
        Long departamentoId,
        @Email @Size(max = 150) String email,
        @Size(max = 30) String telefone,
        @Size(max = 30) String whatsapp,
        @Size(max = 10) String ramal,
        String vinculo,
        @Size(max = 30) String documento,
        LocalDate inicio,
        Boolean ativo,
        @Size(max = 500) String observacao
) {
}
