package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Termo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TermoRepository extends JpaRepository<Termo, Long> {

    List<Termo> findByColaboradorIdOrderByGeradoEmDescIdDesc(Long colaboradorId);
}
