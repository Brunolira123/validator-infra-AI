package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Colaborador da empresa, só no portal (o GLPI não tem): quem responde pelos bens (ti.responsavel.colaborador_id).
 * Os da 1.13 nasceram dos nomes distintos de ti.responsavel (MigracaoTi). Documento (CPF/CNPJ só com dígitos) e
 * vínculo ficam aqui desde a 1.14.0; fora do termo em PDF o documento sai mascarado.
 */
@Entity
@Table(name = "colaborador", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
public class Colaborador {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(length = 100)
    private String cargo;

    @Column(name = "departamento_id")
    private Long departamentoId;

    @Column(length = 150)
    private String email;

    @Column(length = 30)
    private String telefone;

    @Column(length = 30)
    private String whatsapp;

    @Column(length = 10)
    private String ramal;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Vinculo vinculo;

    /** CPF (11) ou CNPJ (14), só dígitos, com os verificadores conferidos (DocumentoFiscal). */
    @Column(length = 14)
    private String documento;

    private LocalDate inicio;

    @Column(nullable = false)
    private boolean ativo = true;

    @Column(name = "desligado_em")
    private LocalDate desligadoEm;

    @Column(length = 500)
    private String observacao;

    @Column(name = "criado_em", nullable = false)
    private Instant criadoEm;

    @Column(name = "alterado_em", nullable = false)
    private Instant alteradoEm;

    public Colaborador(String nome, Instant agora) {
        this.nome = nome;
        this.criadoEm = agora;
        this.alteradoEm = agora;
    }
}
