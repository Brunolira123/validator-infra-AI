package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.ItemDepartamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ItemDepartamentoRepository extends JpaRepository<ItemDepartamento, ResponsavelId> {

    @Modifying
    @Query("delete from ItemDepartamento i where i.departamentoId = :departamentoId")
    int apagarDoDepartamento(@Param("departamentoId") Long departamentoId);
}
