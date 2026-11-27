package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

/**
 * @param fonteDisponivel false quando algum dado veio do último cache porque o GLPI falhou
 * @param atualizadoEm    quando o dado mais antigo da resposta foi lido do GLPI
 */
public record ListaEquipamentosResponse(boolean fonteDisponivel, Instant atualizadoEm, List<EquipamentoResumoResponse> itens) {
}
