package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

/**
 * Computadores que têm um software cujo nome contém o termo buscado; uma linha por computador e software/versão.
 */
public record BuscaSoftwaresResponse(boolean fonteDisponivel, Instant atualizadoEm, String busca, List<Ocorrencia> itens) {

    public record Ocorrencia(int equipamentoId, String equipamento, String usuario, String software, String versao,
                             String categoria) {}
}
