package br.com.vrinteriorpaulista.validator_infra.monitor.controller;

import br.com.vrinteriorpaulista.validator_infra.monitor.dto.VersoesAgenteResponse;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.AtualizacaoAgenteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fica sob /api/monitor/agente/ por ser sobre o agente, mas é do portal: JWT de ADMIN/DIRETORIA (mesmos perfis
 * que definem a versão alvo). O SecurityConfig abre este caminho antes da regra do token do agente.
 */
@RestController
@Tag(name = "Monitoramento: suporte", description = "Situação dos agentes e ambiente (containers) dos clientes")
public class VersoesAgenteController {

    public static final String CAMINHO = "/api/monitor/agente/versoes";

    private final AtualizacaoAgenteService service;

    public VersoesAgenteController(AtualizacaoAgenteService service) {
        this.service = service;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Versões do agente publicadas no Docker Hub, com a mais nova sugerida",
            description = "Só sugere: a versão alvo continua sendo escolhida à mão. Cache de 10 min; com o Docker Hub fora vale o último cache, e sem cache fonteDisponivel=false e lista vazia.")
    @GetMapping(CAMINHO)
    public VersoesAgenteResponse versoes() {
        return service.versoesPublicadas();
    }
}
