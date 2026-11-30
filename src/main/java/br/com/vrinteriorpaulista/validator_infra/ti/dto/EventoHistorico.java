package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.LocalDateTime;

/**
 * Um evento da linha do tempo da ficha.
 *
 * @param em      horário de São Paulo
 * @param usuario quem fez: no GLPI, o usuário do GLPI (o agente, ou o usuário do portal nas gravações feitas por
 *                ele); no portal, o login de quem estava no portal
 */
public record EventoHistorico(LocalDateTime em, TipoEvento tipo, String descricao, OrigemEvento origem, String usuario) {

    public enum TipoEvento { COMPONENTE, USUARIO, PATRIMONIO, OUTRO }

    public enum OrigemEvento { GLPI, PORTAL }
}
