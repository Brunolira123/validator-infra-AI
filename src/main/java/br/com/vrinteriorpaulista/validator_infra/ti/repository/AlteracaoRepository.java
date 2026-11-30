package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlteracaoRepository extends JpaRepository<Alteracao, Long> {

    List<Alteracao> findByItemtypeAndGlpiIdOrderByEmDescIdDesc(String itemtype, Integer glpiId);

    /** Alterações de um computador. */
    default List<Alteracao> findByGlpiIdOrderByEmDescIdDesc(Integer glpiId) {
        return findByItemtypeAndGlpiIdOrderByEmDescIdDesc("Computer", glpiId);
    }
}
