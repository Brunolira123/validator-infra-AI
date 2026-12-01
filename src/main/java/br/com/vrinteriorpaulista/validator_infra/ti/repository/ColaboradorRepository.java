package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ColaboradorRepository extends JpaRepository<Colaborador, Long> {

    /** Departamento apagado: os colaboradores dele ficam sem departamento. */
    @Modifying
    @Query("update Colaborador c set c.departamentoId = null where c.departamentoId = :departamentoId")
    int tirarDoDepartamento(@Param("departamentoId") Long departamentoId);
}
