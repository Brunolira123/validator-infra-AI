package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.LocalDate;

/** Responsável pelo equipamento, cadastrado no portal (texto livre; o GLPI não guarda). */
public record ResponsavelDto(String nome, LocalDate desde, String observacao) {
}
