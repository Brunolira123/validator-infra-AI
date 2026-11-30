package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Responsável por um computador, guardado no portal: o agente do GLPI reescreve o campo contact a cada coleta,
 * então ele não serve para isso.
 */
@Entity
@Table(name = "responsavel", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Responsavel {

    /** id do computador no GLPI */
    @Id
    @Column(name = "glpi_id")
    private Integer glpiId;

    @Column(nullable = false, length = 120)
    private String nome;

    private LocalDate desde;

    @Column(length = 500)
    private String observacao;

    @Column(name = "alterado_por", nullable = false, length = 100)
    private String alteradoPor;

    @Column(name = "alterado_em", nullable = false)
    private Instant alteradoEm;
}
