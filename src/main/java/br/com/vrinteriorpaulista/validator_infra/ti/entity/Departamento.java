package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Departamento (até a 1.13, "sala"; a tabela ti.sala foi renomeada na MigracaoTi). Continua com o retângulo em % da
 * planta, para o desenho do escritório. O departamento de um bem não vem mais da mesa: vem do colaborador
 * responsável ou, sem ele, do próprio item (ti.item_departamento).
 */
@Entity
@Table(name = "departamento", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
public class Departamento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String nome;

    /** canto superior esquerdo */
    @Column(nullable = false)
    private Double x;

    @Column(nullable = false)
    private Double y;

    @Column(nullable = false)
    private Double largura;

    @Column(nullable = false)
    private Double altura;

    @Column(length = 7)
    private String cor;

    public Departamento(String nome, double x, double y, double largura, double altura, String cor) {
        this.nome = nome;
        this.x = x;
        this.y = y;
        this.largura = largura;
        this.altura = altura;
        this.cor = cor;
    }
}
