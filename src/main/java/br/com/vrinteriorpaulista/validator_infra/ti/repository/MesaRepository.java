package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Mesa;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MesaRepository extends JpaRepository<Mesa, Integer> {
}
