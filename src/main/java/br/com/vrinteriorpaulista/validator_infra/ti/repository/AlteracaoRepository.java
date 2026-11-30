package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AlteracaoRepository extends JpaRepository<Alteracao, Long> {

    List<Alteracao> findByGlpiIdOrderByEmDescIdDesc(Integer glpiId);
}
