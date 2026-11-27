package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

/**
 * Alertas de todos os equipamentos agrupados por tipo, do grupo mais grave para o menos grave.
 */
public record AlertasResponse(boolean fonteDisponivel, Instant atualizadoEm, List<Grupo> grupos) {

    public record Grupo(TipoAlerta tipo, StatusEquipamento nivel, int total, List<Ocorrencia> itens) {}

    public record Ocorrencia(int equipamentoId, String equipamento, String usuario, StatusEquipamento nivel, String mensagem) {}
}
