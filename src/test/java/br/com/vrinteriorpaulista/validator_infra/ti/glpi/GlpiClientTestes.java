package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import tools.jackson.databind.JsonNode;

/** Acesso dos testes de outros pacotes ao que é package-private no GlpiClient. */
public final class GlpiClientTestes {

    private GlpiClientTestes() {
    }

    public static JsonNode normalizar(JsonNode lidas, String nome) {
        return GlpiClient.normalizarLigacoes(lidas, nome);
    }
}
