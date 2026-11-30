package br.com.vrinteriorpaulista.validator_infra.ti.dto;

public enum TipoAlerta {
    DISCO_CHEIO,
    SEM_COLETA,
    GARANTIA,
    SEM_PATRIMONIO,
    SOFTWARE_PROIBIDO,
    /** Monitor com série vazia ou só de zeros. */
    MONITOR_SEM_SERIE
}
