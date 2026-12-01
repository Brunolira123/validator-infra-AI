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
     * @param departamento do colaborador responsável ou do item, com a origem; o periférico ligado segue o computador;
     *                     null = sem departamento
     * @param sala        obsoleto desde a 1.14.0: o mesmo que departamento; sai na próxima versão
     */
    public record Item(String itemtype, int id, String nome, String tipo, String tipoOriginal, String patrimonio, ResponsavelDto responsavel,
                       boolean responsavelHerdado, DepartamentoResumo departamento, @Deprecated DepartamentoResumo sala,
                       String estado, BigDecimal valor, LocalDate dataCompra,
                       String notaFiscal, LocalDate garantiaAte) {}
}
