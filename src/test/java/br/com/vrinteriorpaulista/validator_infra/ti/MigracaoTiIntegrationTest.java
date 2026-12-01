package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.ti.config.MigracaoTi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Migrações do ti.responsavel e do ti.alteracao (1.11 → 1.12, documento/vínculo da 1.13.1 e colaboradores da 1.14),
 * num schema montado como estava antes. */
@IntegrationTest
class MigracaoTiIntegrationTest {

    private static final String SCHEMA = "ti_v111";

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void montarComoNa111() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("drop schema if exists " + SCHEMA + " cascade");
        jdbc.execute("create schema " + SCHEMA);
        // como o Hibernate criou na 1.11
        jdbc.execute("create table " + SCHEMA + ".responsavel (glpi_id integer not null, nome varchar(120) not null, "
                + "desde date, observacao varchar(500), alterado_por varchar(100) not null, "
                + "alterado_em timestamp(6) with time zone not null, primary key (glpi_id))");
        jdbc.execute("create table " + SCHEMA + ".alteracao (id bigserial primary key, glpi_id integer not null, "
                + "campo varchar(60) not null, de varchar(500), para varchar(500), usuario varchar(100) not null, "
                + "em timestamp(6) with time zone not null)");
        jdbc.execute("create index ix_alteracao_glpi_id on " + SCHEMA + ".alteracao (glpi_id, em)");
        jdbc.update("insert into " + SCHEMA + ".responsavel values (1, 'Carlos Mendes', '2025-03-02', null, 'carla.dias', now())");
        jdbc.update("insert into " + SCHEMA + ".responsavel values (7, 'Ana Paula', null, 'Notebook com carregador', 'carla.dias', now())");
        jdbc.update("insert into " + SCHEMA + ".alteracao (glpi_id, campo, de, para, usuario, em) "
                + "values (1, 'patrimonio', null, '000143', 'carla.dias', now())");
    }

    @AfterEach
    void apagar() {
        jdbc.execute("drop schema if exists " + SCHEMA + " cascade");
    }

    @Test
    void registrosDa111ViramComputerEAChaveIncluiOItemtype() {
        int migradas = new MigracaoTi(dataSource).migrar(SCHEMA);

        assertThat(migradas).isEqualTo(3);
        assertThat(jdbc.queryForList("select itemtype || '#' || glpi_id || ' ' || nome from " + SCHEMA
                + ".responsavel order by glpi_id", String.class))
                .containsExactly("Computer#1 Carlos Mendes", "Computer#7 Ana Paula");
        assertThat(jdbc.queryForList("select itemtype from " + SCHEMA + ".alteracao", String.class)).containsExactly("Computer");
        assertThat(jdbc.queryForList("select k.column_name from information_schema.table_constraints c "
                        + "join information_schema.key_column_usage k on k.constraint_name = c.constraint_name "
                        + "and k.table_schema = c.table_schema "
                        + "where c.table_schema = ? and c.table_name = 'responsavel' and c.constraint_type = 'PRIMARY KEY' "
                        + "order by k.ordinal_position", String.class, SCHEMA))
                .containsExactly("itemtype", "glpi_id");
        // o monitor 1 convive com o computador 1
        jdbc.update("insert into " + SCHEMA + ".responsavel (itemtype, glpi_id, nome, alterado_por, alterado_em) "
                + "values ('Monitor', 1, 'Ana Paula', 'carla.dias', now())");
        assertThatThrownBy(() -> jdbc.update("insert into " + SCHEMA + ".responsavel (itemtype, glpi_id, nome, "
                + "alterado_por, alterado_em) values ('Computer', 1, 'Outro', 'carla.dias', now())"))
                .hasMessageContaining("duplicate key");
        // linha nova sem itemtype não passa: o default só valeu para as antigas
        assertThatThrownBy(() -> jdbc.update("insert into " + SCHEMA + ".alteracao (glpi_id, campo, usuario, em) "
                + "values (2, 'x', 'carla.dias', now())"))
                .hasMessageContaining("itemtype");
        assertThat(jdbc.queryForList("select indexname from pg_indexes where schemaname = ?", String.class, SCHEMA))
                .doesNotContain("ix_alteracao_glpi_id");
    }

    @Test
    void rodarDeNovoNaoMudaNada() {
        MigracaoTi migracao = new MigracaoTi(dataSource);
        migracao.migrar(SCHEMA);

        assertThat(migracao.migrar(SCHEMA)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from " + SCHEMA + ".responsavel", Integer.class)).isEqualTo(2);
    }

    @Test
    void documentoEVinculoDa1131SaoCriadosUmaVezSemMexerNasLinhas() {
        MigracaoTi migracao = new MigracaoTi(dataSource);
        migracao.migrar(SCHEMA);

        assertThat(colunas()).containsEntry("documento", "character varying(14)")
                .containsEntry("vinculo", "character varying(10)");
        assertThat(jdbc.queryForList("select coalesce(documento, '-') || coalesce(vinculo, '-') from " + SCHEMA
                + ".responsavel", String.class)).containsExactly("--", "--");
        jdbc.update("update " + SCHEMA + ".responsavel set documento = '12345678909', vinculo = 'CLT' where glpi_id = 1");

        // de novo: não recria nem apaga o que já foi preenchido
        assertThat(migracao.migrar(SCHEMA)).isZero();
        assertThat(colunas()).containsEntry("documento", "character varying(14)");
        assertThat(jdbc.queryForObject("select documento || ' ' || vinculo from " + SCHEMA + ".responsavel where glpi_id = 1",
                String.class)).isEqualTo("12345678909 CLT");
    }

    @Test
    void tabelaDa112SemAsColunasNovasGanhaSoAsColunas() {
        jdbc.execute("drop schema if exists " + SCHEMA + " cascade");
        jdbc.execute("create schema " + SCHEMA);
        // como o Hibernate criou na 1.12/1.13.0
        jdbc.execute("create table " + SCHEMA + ".responsavel (itemtype varchar(20) not null, glpi_id integer not null, "
                + "nome varchar(120) not null, desde date, observacao varchar(500), alterado_por varchar(100) not null, "
                + "alterado_em timestamp(6) with time zone not null, primary key (itemtype, glpi_id))");
        jdbc.update("insert into " + SCHEMA + ".responsavel values ('Monitor', 4, 'Ana Paula', null, null, 'carla.dias', now())");

        assertThat(new MigracaoTi(dataSource).migrar(SCHEMA)).isZero();
        assertThat(colunas()).containsKeys("documento", "vinculo");
        assertThat(jdbc.queryForObject("select nome from " + SCHEMA + ".responsavel", String.class)).isEqualTo("Ana Paula");
        assertThat(new MigracaoTi(dataSource).migrar(SCHEMA)).isZero();
    }

    @Test
    void responsaveisViramUmColaboradorPorNomeIgnorandoMaiusculasEEspacos() {
        jdbc.execute("drop schema if exists " + SCHEMA + " cascade");
        jdbc.execute("create schema " + SCHEMA);
        // como estava na 1.13.1
        jdbc.execute("create table " + SCHEMA + ".responsavel (itemtype varchar(20) not null, glpi_id integer not null, "
                + "nome varchar(120) not null, desde date, observacao varchar(500), documento varchar(14), vinculo varchar(10), "
                + "alterado_por varchar(100) not null, alterado_em timestamp(6) with time zone not null, "
                + "primary key (itemtype, glpi_id))");
        String insert = "insert into " + SCHEMA + ".responsavel values (?, ?, ?, ?, ?, ?, ?, 'carla.dias', ?::timestamptz)";
        jdbc.update(insert, "Computer", 1, "Carlos Mendes", java.sql.Date.valueOf("2025-03-02"), "Com carregador", null, null,
                "2026-11-30T10:00:00Z");
        jdbc.update(insert, "Monitor", 4, "  carlos   MENDES ", null, null, "12345678909", "CLT", "2026-11-01T10:00:00Z");
        jdbc.update(insert, "Peripheral", 5, "CARLOS MENDES", null, null, null, null, "2026-10-01T10:00:00Z");
        jdbc.update(insert, "Computer", 7, "Ana Paula", null, null, null, "PJ", "2026-11-15T10:00:00Z");

        MigracaoTi migracao = new MigracaoTi(dataSource);
        migracao.migrar(SCHEMA);

        assertThat(jdbc.queryForList("select nome || ' ' || coalesce(documento, '-') || ' ' || coalesce(vinculo, '-') "
                + "|| ' ' || ativo from " + SCHEMA + ".colaborador order by nome", String.class))
                .containsExactly("Ana Paula - PJ true", "Carlos Mendes 12345678909 CLT true");
        // todas as linhas apontam para o colaborador; desde e observação ficam no responsável
        assertThat(jdbc.queryForList("select r.itemtype || '#' || r.glpi_id || ' ' || c.nome from " + SCHEMA + ".responsavel r "
                + "join " + SCHEMA + ".colaborador c on c.id = r.colaborador_id order by r.itemtype, r.glpi_id", String.class))
                .containsExactly("Computer#1 Carlos Mendes", "Computer#7 Ana Paula", "Monitor#4 Carlos Mendes",
                        "Peripheral#5 Carlos Mendes");
        assertThat(jdbc.queryForObject("select desde || ' ' || observacao from " + SCHEMA + ".responsavel "
                + "where itemtype = 'Computer' and glpi_id = 1", String.class)).isEqualTo("2025-03-02 Com carregador");
        // a coluna antiga fica, sem obrigatoriedade: linha nova não grava nome
        assertThat(jdbc.queryForObject("select is_nullable from information_schema.columns where table_schema = ? "
                + "and table_name = 'responsavel' and column_name = 'nome'", String.class, SCHEMA)).isEqualTo("YES");

        // de novo: nada muda; linha antiga nova com o mesmo nome vai para o colaborador que já existe
        assertThat(migracao.migrarColaboradores(SCHEMA)).isZero();
        jdbc.update(insert, "Printer", 9, "ana  paula", null, null, "12345678000195", null, "2026-11-20T10:00:00Z");
        assertThat(migracao.migrarColaboradores(SCHEMA)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from " + SCHEMA + ".colaborador", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select c.nome || ' ' || c.documento from " + SCHEMA + ".responsavel r join " + SCHEMA
                + ".colaborador c on c.id = r.colaborador_id where r.itemtype = 'Printer'", String.class))
                .isEqualTo("Ana Paula 12345678000195");
    }

    @Test
    void nomeLimpoEChaveDoNome() {
        assertThat(MigracaoTi.nomeLimpo("  Carlos 	  Mendes ")).isEqualTo("Carlos Mendes");
        assertThat(MigracaoTi.chaveDoNome("  CARLOS   mendes")).isEqualTo(MigracaoTi.chaveDoNome("Carlos Mendes"));
        assertThat(MigracaoTi.chaveDoNome(null)).isEmpty();
    }

    private java.util.Map<String, String> colunas() {
        java.util.Map<String, String> c = new java.util.HashMap<>();
        jdbc.query("select column_name, data_type, character_maximum_length from information_schema.columns "
                + "where table_schema = ? and table_name = 'responsavel'", rs -> {
            c.put(rs.getString(1), rs.getString(2) + (rs.getObject(3) != null ? "(" + rs.getInt(3) + ")" : ""));
        }, SCHEMA);
        return c;
    }

    @Test
    void bancoNovoSemAsTabelasNaoFazNada() {
        assertThat(new MigracaoTi(dataSource).migrar("schema_que_nao_existe")).isZero();
        // e o schema ti, criado pelo Hibernate da 1.12, já tem a chave nova
        assertThat(jdbc.queryForList("select column_name from information_schema.columns "
                + "where table_schema = 'ti' and table_name = 'responsavel'", String.class)).contains("itemtype", "colaborador_id");
        assertThat(new MigracaoTi(dataSource).migrar("ti")).isZero();
    }
}
