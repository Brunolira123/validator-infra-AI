package br.com.vrinteriorpaulista.validator_infra.ti.dto;

/**
 * Situação do equipamento e nível de cada alerta, do menos para o mais grave (a ordem é usada para achar o pior).
 * SEM_COLETA fica abaixo de PROBLEMA: um disco cheio continua sendo o que mais pede ação, mesmo com coleta antiga.
 */
public enum StatusEquipamento {
    OK,
    ATENCAO,
    SEM_COLETA,
    PROBLEMA
}
