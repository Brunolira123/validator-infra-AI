package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;

import java.io.Serializable;

/** Chave de ti.alerta_enviado: um alerta de um tipo num item do GLPI. */
public record AlertaEnviadoId(String itemtype, Integer glpiId, TipoAlerta tipo) implements Serializable {
}
