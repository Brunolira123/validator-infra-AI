package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Departamento definido no próprio item, para bem sem responsável (ex.: impressora do Comercial). Com responsável,
 * vale o departamento do colaborador. Chave (itemtype, glpi_id), como ti.responsavel.
 */
@Entity
@Table(name = "item_departamento", schema = "ti")
@IdClass(ResponsavelId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ItemDepartamento {

    @Id
    @Column(length = 20)
    private String itemtype;

    @Id
    @Column(name = "glpi_id")
    private Integer glpiId;

    @Column(name = "departamento_id", nullable = false)
    private Long departamentoId;

    public ResponsavelId chave() {
        return new ResponsavelId(itemtype, glpiId);
    }
}
