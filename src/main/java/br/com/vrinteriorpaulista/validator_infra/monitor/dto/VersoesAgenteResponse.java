package br.com.vrinteriorpaulista.validator_infra.monitor.dto;

import java.time.Instant;
import java.util.List;

public record VersoesAgenteResponse(
        /** false = Docker Hub fora e sem cache: a lista vem vazia e a versão alvo aceita qualquer x.y.z. */
        boolean fonteDisponivel,
        /** Maior versão publicada que não é pré-release; null se não houver. */
        String maisNova,
        /** Da maior para a menor. */
        List<Versao> versoes,
        /** Clientes ativos com versão do agente abaixo de maisNova. */
        long clientesDesatualizados,
        /** Há cliente do piloto abaixo de maisNova e sem versão alvo definida. */
        boolean pilotoPendente
) {
    public record Versao(
            String versao,
            Instant publicadaEm,
            boolean preRelease,
            /** Clientes ativos cujo agente reporta esta versão. */
            long clientesNaVersao,
            /** Clientes ativos cujo último resultado do updater para esta versão foi FALHOU ou ROLLBACK. */
            long falhas
    ) {}
}
