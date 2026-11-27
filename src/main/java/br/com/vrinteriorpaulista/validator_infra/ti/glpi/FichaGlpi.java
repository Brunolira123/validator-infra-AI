package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import tools.jackson.databind.JsonNode;

/**
 * O que o GLPI devolve de um computador, em três chamadas feitas em paralelo e guardadas juntas no cache.
 *
 * @param computador     GET /Computer/{id} com devices, discos, softwares, infocoms e portas de rede
 * @param sistemas       GET /Computer/{id}/Item_OperatingSystem (array; null se o GLPI recusou)
 * @param antivirus      GET /Computer/{id}/ItemAntivirus (array; null se o GLPI recusou)
 */
public record FichaGlpi(JsonNode computador, JsonNode sistemas, JsonNode antivirus) {
}
