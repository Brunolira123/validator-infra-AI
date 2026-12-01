package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.util.List;

/**
 * POST /api/ti/colaboradores/{id}/desligar.
 *
 * @param movimentos o que aconteceu com cada item que era do colaborador
 */
public record DesligamentoResponse(ColaboradorResponse colaborador, List<Movimento> movimentos) {

    /**
     * @param destino        ESTOQUE (responsável retirado e estado do GLPI trocado) ou COLABORADOR (transferido)
     * @param colaboradorId  para quem foi, no destino COLABORADOR
     * @param estadoAnterior estado do GLPI antes, no destino ESTOQUE
     */
    public record Movimento(String itemtype, int id, String nome, String destino, Long colaboradorId, String colaboradorNome,
                            String estadoAnterior) {}
}
