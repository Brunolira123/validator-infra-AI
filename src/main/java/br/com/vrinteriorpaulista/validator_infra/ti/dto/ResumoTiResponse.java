package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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
 * @param porDepartamento     todos os departamentos (por nome) e, se houver bem sem departamento, um último com id
 *                            null e nome "Sem departamento"
 */
public record ResumoTiResponse(boolean fonteDisponivel, Instant atualizadoEm, int total,
                               Map<StatusEquipamento, Integer> porStatus, BigDecimal valorParque, int comMaisDe5Anos,
                               int garantiaVencendo60d, int garantiaVencida, int semPatrimonio, int discoCheio,
                               int semColeta3d, Integer perifericos, BigDecimal valorPerifericos,
                               List<PorDepartamento> porDepartamento) {

    /**
     * @param pcs       computadores do departamento
     * @param valor     soma do valor de todos os bens do departamento (computadores, monitores, periféricos e
     *                  impressoras, sem os baixados)
     * @param problemas bens com status PROBLEMA ou SEM_COLETA
     * @param atencao   bens com status ATENCAO
     */
    public record PorDepartamento(Long id, String nome, String cor, int pcs, BigDecimal valor, int problemas, int atencao) {}
}
