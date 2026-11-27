package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Posição de um computador do GLPI no mapa das mesas. É o único dado do módulo TI guardado no portal.
 */
@Entity
@Table(name = "mesa", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Mesa {

    /** id do computador no GLPI */
    @Id
    @Column(name = "glpi_id")
    private Integer glpiId;

    @Column(nullable = false)
    private Double x;

    @Column(nullable = false)
    private Double y;
}
