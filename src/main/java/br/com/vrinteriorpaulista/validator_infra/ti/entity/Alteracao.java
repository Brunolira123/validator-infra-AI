package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Auditoria do portal: uma linha por campo alterado, com o login de quem estava no portal. No GLPI a alteração
 * aparece sempre feita pelo usuário do portal. itemtype desde a 1.12.0 (as linhas da 1.11 viraram Computer).
 */
@Entity
@Table(name = "alteracao", schema = "ti", indexes = @Index(name = "ix_alteracao_item", columnList = "itemtype, glpi_id, em"))
@Getter
@Setter
@NoArgsConstructor
public class Alteracao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String itemtype;

    @Column(name = "glpi_id", nullable = false)
    private Integer glpiId;

    @Column(nullable = false, length = 60)
    private String campo;

    @Column(length = 500)
    private String de;

    @Column(length = 500)
    private String para;

    @Column(nullable = false, length = 100)
    private String usuario;

    @Column(nullable = false)
    private Instant em;

    public Alteracao(String itemtype, Integer glpiId, String campo, String de, String para, String usuario, Instant em) {
        this.itemtype = itemtype;
        this.glpiId = glpiId;
        this.campo = campo;
        this.de = de;
        this.para = para;
        this.usuario = usuario;
        this.em = em;
    }

    /** Alteração num computador (como na 1.11). */
    public Alteracao(Integer glpiId, String campo, String de, String para, String usuario, Instant em) {
        this("Computer", glpiId, campo, de, para, usuario, em);
    }
}
