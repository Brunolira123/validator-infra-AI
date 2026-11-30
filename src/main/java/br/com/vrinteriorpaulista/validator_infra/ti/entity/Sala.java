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
 * Sala da planta do escritório: retângulo em % da planta, como as mesas. A sala de um computador não é guardada:
 * é a sala cujo retângulo contém a mesa dele.
 */
@Entity
@Table(name = "sala", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
public class Sala {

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

    public boolean contem(double px, double py) {
        return px >= x && px <= x + largura && py >= y && py <= y + altura;
    }

    public double area() {
        return largura * altura;
    }
}
