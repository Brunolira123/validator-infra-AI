package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

public record BuscaSoftwaresResponse(boolean fonteDisponivel, Instant atualizadoEm, String busca, List<Ocorrencia> itens) {

    /**
     * @param programa         nome normalizado (sem versão, sem "(x64)"), o mesmo da visão geral
     * @param versaoMaisAntiga true se este PC está numa versão menor que a mais nova encontrada do mesmo programa
     */
    public record Ocorrencia(int equipamentoId, String equipamento, String usuario, String responsavel,
                             String software, String programa, String versao, String categoria, String grupo,
                             boolean versaoMaisAntiga) {}
}
