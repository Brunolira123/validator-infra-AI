package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import java.time.Instant;

/**
 * Resposta do GLPI com a origem: fonteDisponivel=false quando veio do último cache porque o GLPI falhou.
 * atualizadoEm é quando o dado foi lido do GLPI (não quando foi servido).
 */
public record DadoGlpi<T>(T dados, boolean fonteDisponivel, Instant atualizadoEm) {
}
