package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.LocalDateTime;

/**
 * Uma alteração feita pelo portal (auditoria): uma linha por campo.
 *
 * @param de      valor anterior, já formatado para exibição; null se estava vazio
 * @param para    valor novo; null se foi apagado
 * @param usuario login de quem estava no portal (no GLPI aparece sempre o usuário do portal)
 * @param em      horário de São Paulo
 */
public record AlteracaoDto(Long id, String campo, String de, String para, String usuario, LocalDateTime em) {
}
