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
 * PDF de um termo gerado (1.14.1), guardado byte a byte. Termos de antes da 1.14.1 não têm arquivo.
 */
@Entity
@Table(name = "termo_arquivo", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TermoArquivo {

    @Id
    @Column(name = "termo_id")
    private Long termoId;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] pdf;

    @Column(nullable = false, length = 64)
    private String sha256;

    @Column(nullable = false)
    private Integer tamanho;

    /** nome original do arquivo, para o Content-Disposition */
    @Column(nullable = false, length = 120)
    private String nome;
}
