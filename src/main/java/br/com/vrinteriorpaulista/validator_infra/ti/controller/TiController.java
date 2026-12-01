package br.com.vrinteriorpaulista.validator_infra.ti.controller;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlteracaoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.BuscaSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaEquipamentosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.MesaDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ResumoTiResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.VisaoGeralSoftwaresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapaService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.PatrimonioService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DepartamentoService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.TiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * TI Interna: PCs da empresa lidos do GLPI e patrimônio editado por aqui. Só ADMIN e DIRETORIA (DIRETORIA entra
 * como ADMIN pela hierarquia). Sem a configuração do GLPI, todos respondem 503 "Integração com o GLPI não
 * configurada".
 */
@RestController
@RequestMapping("/api/ti")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "TI Interna", description = "Inventário e patrimônio dos PCs da empresa (GLPI), mapa das mesas e departamentos")
public class TiController {

    private final TiService service;
    private final MapaService mapaService;
    private final DepartamentoService departamentoService;
    private final PatrimonioService patrimonioService;

    public TiController(TiService service, MapaService mapaService, DepartamentoService departamentoService,
                        PatrimonioService patrimonioService) {
        this.service = service;
        this.mapaService = mapaService;
        this.departamentoService = departamentoService;
        this.patrimonioService = patrimonioService;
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

    @Operation(summary = "Edita o patrimônio de um computador (alias de PUT /itens/computador/{id}/patrimonio, com a ficha na resposta)",
            description = "Campo ausente não muda; null apaga. Responde com a ficha atualizada. 403 se o perfil do "
                    + "usuário do portal no GLPI não tiver o direito; 503 com o GLPI fora; 502 se o GLPI recusar.")
    @PutMapping("/equipamentos/{id}/patrimonio")
    public FichaEquipamentoResponse salvarPatrimonio(@PathVariable int id, @RequestBody JsonNode corpo) {
        return patrimonioService.salvar(id, corpo);
    }

    @Operation(summary = "Alterações feitas pelo portal neste computador (auditoria), da mais nova para a mais antiga")
    @GetMapping("/equipamentos/{id}/alteracoes")
    public List<AlteracaoDto> alteracoes(@PathVariable int id) {
        return patrimonioService.alteracoes(id);
    }

    @Operation(summary = "Estados do GLPI que podem ser usados no tipo de item",
            description = "tipo: computador (padrão), monitor, periferico ou impressora.")
    @GetMapping("/estados")
    public List<ItemCadastroGlpi> estados(@RequestParam(defaultValue = "computador") String tipo) {
        return patrimonioService.estados(br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem.doSlug(tipo));
    }

    @Operation(summary = "Fornecedores do GLPI para autocompletar (até 20)")
    @GetMapping("/fornecedores")
    public List<ItemCadastroGlpi> fornecedores(@RequestParam(required = false) String busca) {
        return patrimonioService.fornecedores(busca);
    }

    @Operation(summary = "Painel do escritório: totais do parque")
    @GetMapping("/resumo")
    public ResumoTiResponse resumo() {
        return service.resumo();
    }

    @Operation(summary = "Alertas de todos os computadores, agrupados por tipo")
    @GetMapping("/alertas")
    public AlertasResponse alertas() {
        return service.alertas();
    }

    @Operation(summary = "Computadores que têm um software (busca por parte do nome, sem maiúsculas)",
            description = "versaoMaisAntiga=true no PC que está numa versão menor que a mais nova encontrada do programa.")
    @GetMapping("/softwares")
    public BuscaSoftwaresResponse softwares(@RequestParam String busca,
                                            @RequestParam(defaultValue = "false") boolean incluirSistema) {
        return service.buscarSoftwares(busca, incluirSistema);
    }

    @Operation(summary = "Visão geral dos softwares por grupo, juntos pelo nome sem versão")
    @GetMapping("/softwares/visao-geral")
    public VisaoGeralSoftwaresResponse visaoGeral(@RequestParam(defaultValue = "false") boolean incluirSistema) {
        return service.visaoGeralSoftwares(incluirSistema);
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

    @Operation(summary = "Departamentos (até a 1.13, salas), com o retângulo na planta em %",
            description = "/api/ti/salas continua respondendo igual nesta versão (alias); sai na próxima.")
    @GetMapping({"/departamentos", "/salas"})
    public List<DepartamentoDto> departamentos() {
        return departamentoService.listar();
    }

    @GetMapping({"/departamentos/{id}", "/salas/{id}"})
    public DepartamentoDto departamento(@PathVariable long id) {
        return departamentoService.buscar(id);
    }

    @PostMapping({"/departamentos", "/salas"})
    @ResponseStatus(HttpStatus.CREATED)
    public DepartamentoDto criarDepartamento(@RequestBody @Valid DepartamentoDto departamento) {
        return departamentoService.criar(departamento);
    }

    @PutMapping({"/departamentos/{id}", "/salas/{id}"})
    public DepartamentoDto atualizarDepartamento(@PathVariable long id, @RequestBody @Valid DepartamentoDto departamento) {
        return departamentoService.atualizar(id, departamento);
    }

    @Operation(summary = "Apaga o departamento",
            description = "Os colaboradores dele ficam sem departamento e o departamento definido nos itens é apagado.")
    @DeleteMapping({"/departamentos/{id}", "/salas/{id}"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void apagarDepartamento(@PathVariable long id) {
        departamentoService.apagar(id);
    }
}
