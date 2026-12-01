package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ResponsavelRepository extends JpaRepository<Responsavel, ResponsavelId> {

    List<Responsavel> findByColaboradorId(Long colaboradorId);

    long countByColaboradorId(Long colaboradorId);
}
