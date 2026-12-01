package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Responsável por um bem, guardado no portal: o agente do GLPI reescreve o campo contact a cada coleta, então ele
 * não serve para isso. Chave (itemtype, glpi_id) desde a 1.12.0; os registros da 1.11 viraram itemtype=Computer
 * (ver MigracaoTi). Documento (CPF/CNPJ, só dígitos) e vínculo desde a 1.13.1, para o termo de responsabilidade.
 */
@Entity
@Table(name = "responsavel", schema = "ti")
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

    @Column(nullable = false, length = 120)
    private String nome;

    private LocalDate desde;

    @Column(length = 500)
    private String observacao;

    /** CPF (11) ou CNPJ (14), só dígitos, com os verificadores conferidos (DocumentoFiscal). */
    @Column(length = 14)
    private String documento;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Vinculo vinculo;

    @Column(name = "alterado_por", nullable = false, length = 100)
    private String alteradoPor;

    @Column(name = "alterado_em", nullable = false)
    private Instant alteradoEm;

    public Responsavel(String itemtype, Integer glpiId, String nome, LocalDate desde, String observacao,
                       String alteradoPor, Instant alteradoEm) {
        this.itemtype = itemtype;
        this.glpiId = glpiId;
        this.nome = nome;
        this.desde = desde;
        this.observacao = observacao;
        this.alteradoPor = alteradoPor;
        this.alteradoEm = alteradoEm;
    }

    /** Responsável por um computador (como na 1.11). */
    public Responsavel(Integer glpiId, String nome, LocalDate desde, String observacao, String alteradoPor, Instant alteradoEm) {
        this("Computer", glpiId, nome, desde, observacao, alteradoPor, alteradoEm);
    }

    public ResponsavelId chave() {
        return new ResponsavelId(itemtype, glpiId);
    }
}
