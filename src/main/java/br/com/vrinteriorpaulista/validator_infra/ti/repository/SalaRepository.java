package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Sala;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalaRepository extends JpaRepository<Sala, Long> {
}
