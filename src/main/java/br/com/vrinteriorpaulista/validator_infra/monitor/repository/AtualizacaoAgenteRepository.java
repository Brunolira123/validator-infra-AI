package br.com.vrinteriorpaulista.validator_infra.monitor.repository;

import br.com.vrinteriorpaulista.validator_infra.monitor.entity.AtualizacaoAgente;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AtualizacaoAgenteRepository extends JpaRepository<AtualizacaoAgente, Long> {

    /** A última atualização de cada cliente (uma consulta para a lista do Suporte). */
    @Query("""
            select a from AtualizacaoAgente a
            where a.id in (select max(x.id) from AtualizacaoAgente x group by x.cliente.id)
            """)
    List<AtualizacaoAgente> findUltimaDeCadaCliente();

    /**
     * Por versão alvo, quantos clientes ativos tiveram FALHOU/ROLLBACK como último resultado do updater para
     * aquela versão (uma tentativa posterior que deu ATUALIZADO tira o cliente da conta).
     */
    @Query("""
            select a.versaoAlvo as versao, count(distinct a.cliente.id) as clientes from AtualizacaoAgente a
            where a.id in (select max(x.id) from AtualizacaoAgente x group by x.cliente.id, x.versaoAlvo)
              and a.status in (br.com.vrinteriorpaulista.validator_infra.monitor.entity.StatusAtualizacao.FALHOU,
                               br.com.vrinteriorpaulista.validator_infra.monitor.entity.StatusAtualizacao.ROLLBACK)
              and a.cliente.ativo = true
            group by a.versaoAlvo
            """)
    List<FalhasPorVersao> contarFalhasPorVersao();

    interface FalhasPorVersao {
        String getVersao();
        Long getClientes();
    }
}
