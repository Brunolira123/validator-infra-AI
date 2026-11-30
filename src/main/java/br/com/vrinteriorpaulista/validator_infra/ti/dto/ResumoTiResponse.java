package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * Painel do escritório.
 *
 * @param porStatus           todos os status, inclusive os zerados
 * @param valorParque         soma do valor das infocoms (computadores sem valor não contam)
 * @param comMaisDe5Anos      mais de 5 anos desde a compra ou, sem ela, desde a data da BIOS
 * @param garantiaVencendo60d garantia ainda válida que vence em até app.ti.alertas.garantia-dias (60)
 * @param garantiaVencida     garantia já vencida
 * @param semPatrimonio       sem otherserial no GLPI
 * @param discoCheio          com alerta de disco cheio
 * @param semColeta3d         com alerta de sem coleta (app.ti.alertas.sem-coleta-dias, 3)
 * @param perifericos         periféricos, monitores e impressoras, sem o ruído do agente e sem os baixados; null com o
 *                            GLPI fora e sem cache
 * @param valorPerifericos    soma do valor das infocoms desses itens
 */
public record ResumoTiResponse(boolean fonteDisponivel, Instant atualizadoEm, int total,
                               Map<StatusEquipamento, Integer> porStatus, BigDecimal valorParque, int comMaisDe5Anos,
                               int garantiaVencendo60d, int garantiaVencida, int semPatrimonio, int discoCheio,
                               int semColeta3d, Integer perifericos, BigDecimal valorPerifericos) {
}
