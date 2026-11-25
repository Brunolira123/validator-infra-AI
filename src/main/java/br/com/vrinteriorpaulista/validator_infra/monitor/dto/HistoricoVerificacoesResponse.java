package br.com.vrinteriorpaulista.validator_infra.monitor.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Rotina do dia de um cliente ativo (Suporte → Monitoramento): por dia e por tipo de verificação, o status da
 * última execução recebida naquele dia.
 *
 * @param dias           do mais antigo para hoje, um por dia da janela (dia sem execução vem como NAO_RODOU)
 * @param falhasSeguidas por tipo: quantos dias seguidos, até hoje, o tipo está em FALHA ou ERRO. NAO_RODOU e
 *                       NAO_SE_APLICA não zeram nem contam; OK zera
 */
public record HistoricoVerificacoesResponse(Long clienteId, List<Dia> dias, Map<String, Integer> falhasSeguidas) {

    public record Dia(LocalDate data, List<Verificacao> verificacoes) {}

    /** lojas: quantas lojas trouxeram o tipo; falhas: em quantas ele falhou (0 e 0 quando não verificou). */
    public record Verificacao(String tipo, Status status, long lojas, long falhas) {}

    public enum Status {
        /** Rodou e nenhuma loja falhou. */
        OK,
        /** Alguma loja falhou. */
        FALHA,
        /** A execução deu erro (ex.: banco fora do ar) e não chegou a verificar. */
        ERRO,
        /** Nenhuma execução recebida no dia. */
        NAO_RODOU,
        /** Houve execução, mas nenhuma loja trouxe esse tipo (ex.: agente 2.4.3+ sem loja que usa consistência). */
        NAO_SE_APLICA
    }
}
