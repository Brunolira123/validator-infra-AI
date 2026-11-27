package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Item da lista e cabeçalho da ficha. Datas e horas no fuso de São Paulo, sem offset.
 *
 * @param patrimonio  número de inventário do GLPI (otherserial)
 * @param discoUsoPct uso do volume mais cheio (só volumes com letra ou ponto de montagem real); null sem ficha
 */
public record EquipamentoResumoResponse(
        int id,
        String nome,
        String tipo,
        String fabricante,
        String modelo,
        String serie,
        String patrimonio,
        String usuario,
        OrigemUsuario usuarioOrigem,
        String local,
        LocalDateTime ultimaColeta,
        LocalDateTime ultimoBoot,
        String sistema,
        Integer discoUsoPct,
        LocalDate garantiaAte,
        StatusEquipamento status,
        List<AlertaTi> alertas
) {
}
