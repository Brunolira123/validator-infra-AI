package br.com.vrinteriorpaulista.validator_infra.ti.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.jpa.autoconfigure.EntityManagerFactoryDependsOnPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

/**
 * Migração do schema ti da 1.11 para a 1.12, antes do Hibernate (o ddl-auto=update não troca chave primária nem
 * cria coluna NOT NULL numa tabela com linhas):
 * <ul>
 *   <li>ti.responsavel ganha itemtype, com as linhas existentes como Computer, e a chave passa a ser
 *   (itemtype, glpi_id);</li>
 *   <li>ti.alteracao ganha itemtype, com as linhas existentes como Computer.</li>
 * </ul>
 * Idempotente: sem a tabela (banco novo) ou com a coluna já criada, não faz nada.
 */
@Slf4j
public class MigracaoTi {

    private final JdbcTemplate jdbc;

    public MigracaoTi(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    /** @return quantas linhas viraram Computer (responsável + auditoria) */
    public int migrar(String schema) {
        int linhas = 0;
        if (tabela(schema, "responsavel") && !coluna(schema, "responsavel", "itemtype")) {
            jdbc.execute("alter table " + schema + ".responsavel add column itemtype varchar(20) not null default 'Computer'");
            jdbc.execute("alter table " + schema + ".responsavel alter column itemtype drop default");
            for (String pk : jdbc.queryForList("select constraint_name from information_schema.table_constraints "
                    + "where table_schema = ? and table_name = 'responsavel' and constraint_type = 'PRIMARY KEY'",
                    String.class, schema)) {
                jdbc.execute("alter table " + schema + ".responsavel drop constraint \"" + pk.replace("\"", "") + "\"");
            }
            jdbc.execute("alter table " + schema + ".responsavel add primary key (itemtype, glpi_id)");
            int n = contar(schema, "responsavel");
            log.info("TI 1.12: {} responsáveis da 1.11 migrados para itemtype=Computer", n);
            linhas += n;
        }
        if (tabela(schema, "alteracao") && !coluna(schema, "alteracao", "itemtype")) {
            jdbc.execute("alter table " + schema + ".alteracao add column itemtype varchar(20) not null default 'Computer'");
            jdbc.execute("alter table " + schema + ".alteracao alter column itemtype drop default");
            jdbc.execute("drop index if exists " + schema + ".ix_alteracao_glpi_id");
            int n = contar(schema, "alteracao");
            log.info("TI 1.12: {} linhas de auditoria da 1.11 migradas para itemtype=Computer", n);
            linhas += n;
        }
        return linhas;
    }

    private boolean tabela(String schema, String tabela) {
        return !jdbc.queryForList("select 1 from information_schema.tables where table_schema = ? and table_name = ?",
                Integer.class, schema, tabela).isEmpty();
    }

    private boolean coluna(String schema, String tabela, String coluna) {
        List<Integer> r = jdbc.queryForList("select 1 from information_schema.columns "
                + "where table_schema = ? and table_name = ? and column_name = ?", Integer.class, schema, tabela, coluna);
        return !r.isEmpty();
    }

    private int contar(String schema, String tabela) {
        Integer n = jdbc.queryForObject("select count(*) from " + schema + "." + tabela, Integer.class);
        return n == null ? 0 : n;
    }

    @Configuration
    static class Registro {

        /** O EntityManagerFactory (e o ddl-auto) só sobe depois da migração. */
        @Bean
        static EntityManagerFactoryDependsOnPostProcessor emfDependeDaMigracaoTi() {
            return new EntityManagerFactoryDependsOnPostProcessor("migracaoTi") {
            };
        }

        @Bean
        MigracaoTi migracaoTi(DataSource dataSource) {
            MigracaoTi migracao = new MigracaoTi(dataSource);
            migracao.migrar("ti");
            return migracao;
        }
    }
}
