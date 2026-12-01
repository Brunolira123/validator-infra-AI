package br.com.vrinteriorpaulista.validator_infra.ti.controller;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.ColaboradorRequest;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ColaboradorResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DesligamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaColaboradoresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ColaboradorService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DocumentosTiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/**
 * TI 1.14: colaboradores (só no portal), com os bens sob responsabilidade, desligamento e termo com todos os itens.
 * Só ADMIN e DIRETORIA, como o resto do módulo: contatos e documento (mascarado) não saem para outros perfis.
 */
@RestController
@RequestMapping("/api/ti/colaboradores")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "TI Interna", description = "Inventário e patrimônio dos PCs da empresa (GLPI), mapa das mesas e departamentos")
public class TiColaboradorController {

    private final ColaboradorService service;

    public TiColaboradorController(ColaboradorService service) {
        this.service = service;
    }

    @Operation(summary = "Colaboradores com contatos, vínculo, departamento e os bens sob responsabilidade",
            description = "busca: nome, cargo, e-mail, telefone, WhatsApp ou ramal. vinculo: CLT, PJ, ESTAGIO, OUTRO. "
                    + "departamento: id, nome ou \"sem\". semEquipamento=true só quem não tem itens. Desligados só com "
                    + "incluirDesligados=true. alertas é o pior status entre os itens.")
    @GetMapping
    public ListaColaboradoresResponse listar(@RequestParam(required = false) String busca,
                                             @RequestParam(required = false) String vinculo,
                                             @RequestParam(required = false) String departamento,
                                             @RequestParam(required = false) Boolean semEquipamento,
                                             @RequestParam(defaultValue = "false") boolean incluirDesligados) {
        return service.listar(new ColaboradorService.Filtro(busca, vinculo, departamento, semEquipamento, incluirDesligados));
    }

    @Operation(summary = "Um colaborador, com os itens e os termos gerados")
    @GetMapping("/{id}")
    public ColaboradorResponse buscar(@PathVariable long id) {
        return service.buscar(id);
    }

    @Operation(summary = "Cadastra um colaborador", description = "documento: CPF ou CNPJ válido, com ou sem pontuação.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ColaboradorResponse criar(@RequestBody @Valid ColaboradorRequest dados) {
        return service.criar(dados);
    }

    @Operation(summary = "Altera o cadastro do colaborador",
            description = "Como o PUT de patrimônio: campo ausente não muda, null explícito (ou texto vazio) apaga. "
                    + "ativo=false com itens responde 409: use o desligamento.")
    @PutMapping("/{id}")
    public ColaboradorResponse atualizar(@PathVariable long id, @RequestBody JsonNode corpo) {
        return service.atualizar(id, corpo);
    }

    @Operation(summary = "Exclui o colaborador", description = "Só sem itens vinculados; com itens, 409 \"Devolva ou "
            + "transfira os N itens antes\".")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void apagar(@PathVariable long id) {
        service.apagar(id);
    }

    @Operation(summary = "Desliga o colaborador e transfere ou libera os itens",
            description = "{ \"data\": \"AAAA-MM-DD\", \"destinoItens\": \"ESTOQUE\" | colaboradorId }. Para o estoque, tira "
                    + "o responsável e muda o estado no GLPI para app.ti.estado-estoque (Estoque). Tudo na auditoria.")
    @PostMapping("/{id}/desligar")
    public DesligamentoResponse desligar(@PathVariable long id, @RequestBody JsonNode corpo) {
        return service.desligar(id, corpo);
    }

    @Operation(summary = "Termo de responsabilidade com todos os itens do colaborador",
            description = "400 sem vínculo ou sem itens. Fica no histórico de termos do colaborador.")
    @GetMapping(value = "/{id}/termo.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> termo(@PathVariable long id) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + DocumentosTiService.nomeDoTermoDoColaborador(id) + "\"")
                .body(service.termo(id));
    }
}
