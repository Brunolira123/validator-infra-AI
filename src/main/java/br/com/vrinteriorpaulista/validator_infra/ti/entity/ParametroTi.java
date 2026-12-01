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

/** Marcos do módulo que acontecem uma vez só (ex.: departamentos padrão já criados). */
@Entity
@Table(name = "parametro", schema = "ti")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ParametroTi {

    public static final String DEPARTAMENTOS_PADRAO = "departamentos-padrao";

    @Id
    @Column(length = 60)
    private String chave;

    @Column(length = 200)
    private String valor;

    @Column(nullable = false)
    private Instant em;
}
