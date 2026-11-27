package br.com.vrinteriorpaulista.validator_infra.ti.controller;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.BuscaSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaEquipamentosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.MesaDto;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapaService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.TiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * TI Interna: PCs da empresa lidos do GLPI. Só ADMIN e DIRETORIA (DIRETORIA entra como ADMIN pela hierarquia).
 * Sem a configuração do GLPI, todos respondem 503 "Integração com o GLPI não configurada".
 */
@RestController
@RequestMapping("/api/ti")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "TI Interna", description = "Inventário e patrimônio dos PCs da empresa (GLPI) e mapa das mesas")
public class TiController {

    private final TiService service;
    private final MapaService mapaService;

    public TiController(TiService service, MapaService mapaService) {
        this.service = service;
        this.mapaService = mapaService;
    }

    @Operation(summary = "Computadores do GLPI com status e alertas",
            description = "Cache de 5 min. Com o GLPI fora vale o último cache, com fonteDisponivel=false; sem cache, 503.")
    @GetMapping("/equipamentos")
    public ListaEquipamentosResponse listar() {
        return service.listar();
    }

    @Operation(summary = "Ficha completa de um computador",
            description = "Softwares da categoria system ficam ocultos, exceto com incluirSistema=true.")
    @GetMapping("/equipamentos/{id}")
    public FichaEquipamentoResponse ficha(@PathVariable int id,
                                          @RequestParam(defaultValue = "false") boolean incluirSistema) {
        return service.ficha(id, incluirSistema);
    }

    @Operation(summary = "Alertas de todos os computadores, agrupados por tipo")
    @GetMapping("/alertas")
    public AlertasResponse alertas() {
        return service.alertas();
    }

    @Operation(summary = "Computadores que têm um software (busca por parte do nome, sem maiúsculas)")
    @GetMapping("/softwares")
    public BuscaSoftwaresResponse softwares(@RequestParam String busca,
                                            @RequestParam(defaultValue = "false") boolean incluirSistema) {
        return service.buscarSoftwares(busca, incluirSistema);
    }

    @Operation(summary = "Posição das mesas no mapa (só no portal, nada vai para o GLPI)")
    @GetMapping("/mapa")
    public List<MesaDto> mapa() {
        return mapaService.listar();
    }

    @Operation(summary = "Substitui o mapa das mesas", description = "Computador que não vier na lista sai do mapa.")
    @PutMapping("/mapa")
    public List<MesaDto> salvarMapa(@RequestBody List<@Valid MesaDto> mesas) {
        return mapaService.salvar(mesas);
    }
}
