package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Todos os bens (computadores, monitores, periféricos e impressoras), sem o ruído do agente e sem os baixados.
 * Totais sobre a lista filtrada.
 */
public record PatrimonioResponse(boolean fonteDisponivel, Instant atualizadoEm, Totais totais, List<Item> itens) {

    /** @param porTipo por tipo de item (computador, monitor, periferico, impressora), só os que aparecem */
    public record Totais(int quantidade, BigDecimal valor, Map<String, Total> porTipo) {}

    public record Total(int quantidade, BigDecimal valor) {}

    /**
     * @param tipo        tipo do bem: tipo do computador (Notebook, Desktop), do periférico (Mouse), Monitor ou Impressora
     * @param tipoOriginal num computador, o tipo que veio do GLPI quando foi trocado por "Notebook" (dock); senão null
     * @param responsavel o do item ou, num periférico, o do computador ligado (responsavelHerdado=true)
     * @param sala        a da mesa do computador (o periférico herda a do computador ligado)
     */
    public record Item(String itemtype, int id, String nome, String tipo, String tipoOriginal, String patrimonio, ResponsavelDto responsavel,
                       boolean responsavelHerdado, SalaResumo sala, String estado, BigDecimal valor, LocalDate dataCompra,
                       String notaFiscal, LocalDate garantiaAte) {}
}
