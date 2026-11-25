package br.com.vrinteriorpaulista.validator_infra.monitor.repository;

import br.com.vrinteriorpaulista.validator_infra.monitor.entity.Execucao;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExecucaoRepository extends JpaRepository<Execucao, Long> {

    Optional<Execucao> findFirstByClienteIdOrderByIdDesc(Long clienteId);

    List<Execucao> findByClienteIdAndRecebidoEmAfterOrderByIdDesc(Long clienteId, Instant desde);

    @Query("""
            select e.cliente.id as clienteId, e.versaoBanco as versaoBanco from Execucao e
            where e.id in (select max(x.id) from Execucao x group by x.cliente.id)
            """)
    List<VersaoBancoCliente> findVersaoBancoDaUltimaExecucao();

    /** Resumo da última execução de cada cliente, sem carregar as entidades (lista única). */
    @Query("""
            select e.id as id, e.cliente.id as clienteId, e.recebidoEm as recebidoEm, e.ok as ok, e.erro as erro,
                   e.versaoBanco as versaoBanco, e.encerramentoAutomatico as encerramentoAutomatico,
                   e.consistenciaAutomatica as consistenciaAutomatica
            from Execucao e
            where e.id in (select max(x.id) from Execucao x group by x.cliente.id)
            """)
    List<UltimaExecucao> findResumoDaUltimaExecucao();

    /** Resultados (loja, tipo, ok) da última execução de cada cliente. */
    @Query("""
            select r.execucao.cliente.id as clienteId, r.lojaId as lojaId, r.tipo as tipo, r.ok as ok
            from ResultadoVerificacao r
            where r.execucao.id in (select max(x.id) from Execucao x group by x.cliente.id)
            """)
    List<ResultadoDaUltima> findResultadosDaUltimaExecucao();

    // ---- Histórico de verificações (GET /api/monitor/historico-verificacoes): três consultas agregadas ----

    /** Última execução de cada cliente ativo em cada dia (no fuso dado) desde o instante dado. */
    @Query(nativeQuery = true, value = """
            select u.cliente_id as "clienteId", u.dia as "dia", u.com_erro as "comErro" from (
                select distinct on (x.cliente_id, x.dia) x.cliente_id, x.dia, x.id, x.com_erro
                from (select e.cliente_id, cast(e.recebido_em at time zone :fuso as date) as dia, e.id,
                             e.erro is not null as com_erro
                      from monitor.execucao e
                      join monitor.cliente c on c.id = e.cliente_id
                      where c.ativo and e.recebido_em >= :desde) x
                order by x.cliente_id, x.dia, x.id desc
            ) u
            """)
    List<ExecucaoDoDia> findUltimaExecucaoPorDia(Instant desde, String fuso);

    /** Lojas e lojas com falha por tipo, na última execução de cada cliente ativo em cada dia. */
    @Query(nativeQuery = true, value = """
            with ultimas as (
                select distinct on (x.cliente_id, x.dia) x.cliente_id, x.dia, x.id, x.com_erro
                from (select e.cliente_id, cast(e.recebido_em at time zone :fuso as date) as dia, e.id,
                             e.erro is not null as com_erro
                      from monitor.execucao e
                      join monitor.cliente c on c.id = e.cliente_id
                      where c.ativo and e.recebido_em >= :desde) x
                order by x.cliente_id, x.dia, x.id desc
            )
            select u.cliente_id as "clienteId", u.dia as "dia", r.tipo as "tipo",
                   count(distinct r.loja_id) as "lojas",
                   count(distinct r.loja_id) filter (where not r.ok) as "falhas"
            from ultimas u
            join monitor.resultado r on r.execucao_id = u.id
            group by u.cliente_id, u.dia, r.tipo
            """)
    List<TipoDoDia> findTiposDaUltimaExecucaoPorDia(Instant desde, String fuso);

    /** Tipos de verificação que aparecem em qualquer execução de cliente ativo desde o instante dado. */
    @Query(nativeQuery = true, value = """
            select distinct r.tipo
            from monitor.resultado r
            join monitor.execucao e on e.id = r.execucao_id
            join monitor.cliente c on c.id = e.cliente_id
            where c.ativo and e.recebido_em >= :desde
            """)
    List<String> findTiposDesde(Instant desde);

    interface ExecucaoDoDia {
        Long getClienteId();
        LocalDate getDia();
        Boolean getComErro();
    }

    interface TipoDoDia {
        Long getClienteId();
        LocalDate getDia();
        String getTipo();
        Long getLojas();
        Long getFalhas();
    }

    interface UltimaExecucao {
        Long getId();
        Long getClienteId();
        Instant getRecebidoEm();
        Boolean getOk();
        String getErro();
        String getVersaoBanco();
        Boolean getEncerramentoAutomatico();
        Boolean getConsistenciaAutomatica();
    }

    interface ResultadoDaUltima {
        Long getClienteId();
        Long getLojaId();
        String getTipo();
        Boolean getOk();
    }

    interface VersaoBancoCliente {
        Long getClienteId();
        String getVersaoBanco();
    }
}
