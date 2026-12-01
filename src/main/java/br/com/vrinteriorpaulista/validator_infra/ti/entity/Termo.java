package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Histórico dos termos de responsabilidade gerados (1.14.0): o do colaborador (todos os itens dele) e o de um item.
 * Guarda a foto dos itens no momento, sem o documento.
 */
@Entity
@Table(name = "termo", schema = "ti", indexes = @Index(name = "ix_termo_colaborador", columnList = "colaborador_id, gerado_em"))
@Getter
@Setter
@NoArgsConstructor
public class Termo {

    public enum Escopo {COLABORADOR, ITEM}

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "colaborador_id")
    private Long colaboradorId;

    @Column(name = "colaborador_nome", nullable = false, length = 120)
    private String colaboradorNome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Escopo escopo;

    /** no termo de um item: o item */
    @Column(length = 20)
    private String itemtype;

    @Column(name = "glpi_id")
    private Integer glpiId;

    @Column(name = "gerado_em", nullable = false)
    private Instant geradoEm;

    /** login de quem gerou */
    @Column(name = "gerado_por", nullable = false, length = 100)
    private String geradoPor;

    @Column(name = "gerado_por_nome", length = 150)
    private String geradoPorNome;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "termo_item", schema = "ti", joinColumns = @JoinColumn(name = "termo_id"))
    @OrderColumn(name = "ordem")
    private List<Item> itens = new ArrayList<>();

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {

        @Column(length = 20)
        private String itemtype;

        @Column(name = "glpi_id")
        private Integer glpiId;

        @Column(length = 255)
        private String nome;

        @Column(length = 80)
        private String tipo;

        @Column(length = 255)
        private String patrimonio;

        @Column(precision = 14, scale = 2)
        private BigDecimal valor;
    }
}
