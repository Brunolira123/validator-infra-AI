package br.com.vrinteriorpaulista.validator_infra.ti.repository;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviado;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviadoId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertaEnviadoRepository extends JpaRepository<AlertaEnviado, AlertaEnviadoId> {
}
