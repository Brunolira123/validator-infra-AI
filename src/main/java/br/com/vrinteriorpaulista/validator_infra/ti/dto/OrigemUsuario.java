package br.com.vrinteriorpaulista.validator_infra.ti.dto;

/**
 * GLPI = usuário atribuído ao equipamento no GLPI (users_id); LOGADO = quem estava logado na última coleta do
 * agente (campo contact, sem o @HOST).
 */
public enum OrigemUsuario {
    GLPI,
    LOGADO
}
