package br.com.vrinteriorpaulista.validator_infra.ti.config;

import br.com.vrinteriorpaulista.validator_infra.ti.service.ClassificadorPeriferico;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ClassificadorSoftware;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.service.RegrasAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.service.TipoComputador;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.ZoneId;
import java.util.List;

/**
 * Módulo TI Interna: inventário e patrimônio dos PCs, monitores, periféricos e impressoras da empresa no GLPI
 * (fonte oficial; o portal grava lá o patrimônio, o estado, a aquisição, os periféricos cadastrados à mão e a
 * ligação deles aos PCs). O portal guarda no schema "ti" só o que o GLPI não tem: mesas, salas, responsável e a
 * auditoria das alterações. Sem GLPI_URL, GLPI_APP_TOKEN e GLPI_USER_TOKEN o módulo fica desligado
 * e os endpoints respondem 503.
 */
@Configuration
public class TiConfig {

    @Bean
    MapeadorGlpi mapeadorGlpi(@Value("${app.ti.glpi.fuso:UTC}") String fusoGlpi,
                              @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso,
                              @Value("${app.ti.softwares-categorias-ocultas:system}") List<String> categoriasOcultas,
                              @Value("${app.ti.softwares-grupos:}") String grupos,
                              TipoComputador tipoComputador) {
        return new MapeadorGlpi(ZoneId.of(fusoGlpi), ZoneId.of(fuso), categoriasOcultas, new ClassificadorSoftware(grupos),
                tipoComputador);
    }

    /** Tipos de computador que são a dock onde o notebook estava encaixado na coleta: viram Notebook. */
    @Bean
    TipoComputador tipoComputador(@Value("${app.ti.computador-tipos-notebook:Docking Station,Port Replicator,Expansion Chassis}")
                                  List<String> tiposNotebook) {
        return new TipoComputador(tiposNotebook);
    }

    @Bean
    RegrasAlerta regrasAlerta(@Value("${app.ti.alertas.disco-pct:90}") int discoPct,
                              @Value("${app.ti.alertas.sem-coleta-dias:3}") int semColetaDias,
                              @Value("${app.ti.alertas.garantia-dias:60}") int garantiaDias,
                              @Value("${app.ti.alertas.sem-patrimonio:true}") boolean semPatrimonio,
                              @Value("${app.ti.softwares-proibidos:}") List<String> softwaresProibidos,
                              @Value("${app.ti.alertas.sem-patrimonio-tipos:Computer,Monitor}") List<String> semPatrimonioTipos) {
        return new RegrasAlerta(new RegrasAlerta.Limites(discoPct, semColetaDias, garantiaDias, semPatrimonio,
                softwaresProibidos, new java.util.LinkedHashSet<>(semPatrimonioTipos)));
    }

    /** Ruído dos periféricos criados pelo agente (leitor de cartão, hub USB, celular em MTP...). */
    @Bean
    ClassificadorPeriferico classificadorPeriferico(@Value("${app.ti.perifericos-ignorar:}") List<String> ignorar,
                                                    @Value("${app.ti.monitores.paineis-embutidos:}") List<String> paineis) {
        return new ClassificadorPeriferico(ignorar, paineis);
    }
}
