package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.TermoArquivo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Set;

public interface TermoArquivoRepository extends JpaRepository<TermoArquivo, Long> {

    @Query("select a.termoId from TermoArquivo a where a.termoId in :ids")
    Set<Long> arquivados(Collection<Long> ids);
}
