package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Responsável por um bem, guardado no portal: o agente do GLPI reescreve o campo contact a cada coleta, então ele
 * não serve para isso. Chave (itemtype, glpi_id) desde a 1.12.0. Desde a 1.14.0 aponta para um colaborador
 * (ti.colaborador), onde ficam nome, documento e vínculo; a coluna nome antiga ficou só para leitura durante a
 * transição (nomeLegado), e documento/vínculo da 1.13.1 foram levados para o colaborador pela MigracaoTi.
 */
@Entity
@Table(name = "responsavel", schema = "ti", indexes = @Index(name = "ix_responsavel_colaborador", columnList = "colaborador_id"))
@IdClass(ResponsavelId.class)
@Getter
@Setter
@NoArgsConstructor
public class Responsavel {

    /** Computer, Monitor, Peripheral ou Printer */
    @Id
    @Column(length = 20)
    private String itemtype;

    /** id do item no GLPI */
    @Id
    @Column(name = "glpi_id")
    private Integer glpiId;

    @Column(name = "colaborador_id")
    private Long colaboradorId;

    /** Nome gravado até a 1.13; o portal não escreve mais nesta coluna. */
    @Column(name = "nome", length = 120, insertable = false, updatable = false)
    private String nomeLegado;

    private LocalDate desde;

    @Column(length = 500)
    private String observacao;

    @Column(name = "alterado_por", nullable = false, length = 100)
    private String alteradoPor;

    @Column(name = "alterado_em", nullable = false)
    private Instant alteradoEm;

    public Responsavel(String itemtype, Integer glpiId, Long colaboradorId, LocalDate desde, String observacao,
                       String alteradoPor, Instant alteradoEm) {
        this.itemtype = itemtype;
        this.glpiId = glpiId;
        this.colaboradorId = colaboradorId;
        this.desde = desde;
        this.observacao = observacao;
        this.alteradoPor = alteradoPor;
        this.alteradoEm = alteradoEm;
    }

    public ResponsavelId chave() {
        return new ResponsavelId(itemtype, glpiId);
    }
}
