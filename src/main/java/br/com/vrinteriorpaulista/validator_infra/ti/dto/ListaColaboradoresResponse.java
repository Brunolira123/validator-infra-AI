package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * GET /api/ti/colaboradores.
 *
 * @param fonteDisponivel false com o GLPI fora: os itens vêm só com tipo e id, sem nome, valor nem alertas
 * @param totais          sobre os colaboradores da busca, do departamento e de incluirDesligados, antes dos filtros
 *                        de vínculo e de sem equipamento (para os contadores dos filtros)
 */
public record ListaColaboradoresResponse(boolean fonteDisponivel, Totais totais, List<ColaboradorResponse> itens) {

    /**
     * @param porVinculo só os vínculos com alguém; "SEM" para quem não tem vínculo
     */
    public record Totais(int pessoas, int comEquipamento, int semEquipamento, BigDecimal valor,
                         Map<String, Integer> porVinculo) {}

    public static String chave(Vinculo v) {
        return v == null ? "SEM" : v.name();
    }
}
