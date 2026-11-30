package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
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

/**
 * Estado dos alertas da TI já avisados no Discord, para não repetir: um alerta aberto tem resolvidoEm null; ao
 * resolver, recebe a data (e o aviso de "resolvido"); se voltar, reabre com um novo desde (e um novo aviso).
 * nome e mensagem são os do último aviso, para o "resolvido" dizer de quem é.
 */
@Entity
@Table(name = "alerta_enviado", schema = "ti")
@IdClass(AlertaEnviadoId.class)
@Getter
@Setter
@NoArgsConstructor
public class AlertaEnviado {

    /** Computer ou Monitor */
    @Id
    @Column(length = 20)
    private String itemtype;

    @Id
    @Column(name = "glpi_id")
    private Integer glpiId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private TipoAlerta tipo;

    @Column(nullable = false)
    private Instant desde;

    @Column(name = "resolvido_em")
    private Instant resolvidoEm;

    @Column(length = 200)
    private String nome;

    @Column(length = 500)
    private String mensagem;

    public AlertaEnviado(AlertaEnviadoId id, Instant desde, String nome, String mensagem) {
        this.itemtype = id.itemtype();
        this.glpiId = id.glpiId();
        this.tipo = id.tipo();
        this.desde = desde;
        this.nome = nome;
        this.mensagem = mensagem;
    }

    public AlertaEnviadoId chave() {
        return new AlertaEnviadoId(itemtype, glpiId, tipo);
    }

    public boolean aberto() {
        return resolvidoEm == null;
    }
}
