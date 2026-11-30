package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

/**
 * @param total   itens devolvidos
 * @param ocultos ruído do agente que ficou de fora (com incluirOcultos=true eles vêm, marcados com oculto=true)
 */
public record ListaPerifericosResponse(boolean fonteDisponivel, Instant atualizadoEm, int total, int ocultos,
                                       List<PerifericoDto> itens) {
}
