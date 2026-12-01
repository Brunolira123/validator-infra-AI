package br.com.vrinteriorpaulista.validator_infra.ti.controller;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlteracaoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaPerifericosResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PatrimonioResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DepartamentoService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DocumentosTiService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.PatrimonioService;
import br.com.vrinteriorpaulista.validator_infra.ti.service.PerifericoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * TI Interna 1.12: periféricos, monitores e impressoras do GLPI e a tela Patrimônio com todos os bens. Mesmos
 * perfis do TiController (ADMIN e DIRETORIA).
 */
@RestController
@RequestMapping("/api/ti")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "TI Interna", description = "Inventário e patrimônio dos PCs da empresa (GLPI), mapa das mesas e departamentos")
public class TiParqueController {

    private final ParqueService parque;
    private final PerifericoService perifericos;
    private final PatrimonioService patrimonio;
    private final DocumentosTiService documentos;
    private final DepartamentoService departamentos;

    public TiParqueController(ParqueService parque, PerifericoService perifericos, PatrimonioService patrimonio,
                              DocumentosTiService documentos, DepartamentoService departamentos) {
        this.departamentos = departamentos;
        this.parque = parque;
        this.perifericos = perifericos;
        this.patrimonio = patrimonio;
        this.documentos = documentos;
    }

    // ---- Periféricos ----

    @Operation(summary = "Periféricos, monitores e impressoras do GLPI",
            description = "tipo: Mouse, Monitor, periferico, impressora... semDono=true só os sem responsável (nem o do "
                    + "computador). O ruído do agente (app.ti.perifericos-ignorar) fica de fora e é contado em ocultos.")
    @GetMapping("/perifericos")
    public ListaPerifericosResponse perifericos(@RequestParam(required = false) String tipo,
                                                @RequestParam(required = false) Boolean semDono,
                                                @RequestParam(defaultValue = "false") boolean incluirOcultos) {
        return parque.perifericos(tipo, semDono, incluirOcultos);
    }

    @GetMapping("/perifericos/{id}")
    public PerifericoDto periferico(@PathVariable int id, @RequestParam(defaultValue = "Peripheral") String itemtype) {
        return parque.periferico(TipoItem.doItemtype(itemtype), id);
    }

    @Operation(summary = "Cadastra um periférico (ou monitor, com tipo Monitor) no GLPI",
            description = "Cria o tipo, o fabricante e o modelo se não existirem, liga ao computador (computadorId) e grava "
                    + "patrimônio, responsável e aquisição como no editor de patrimônio.")
    @PostMapping("/perifericos")
    @ResponseStatus(HttpStatus.CREATED)
    public PerifericoDto criar(@RequestBody JsonNode corpo) {
        return perifericos.criar(corpo);
    }

    @Operation(summary = "Edita cadastro e patrimônio de um periférico, monitor ou impressora (parcial)")
    @PutMapping("/perifericos/{id}")
    public PerifericoDto atualizar(@PathVariable int id, @RequestParam(defaultValue = "Peripheral") String itemtype,
                                   @RequestBody JsonNode corpo) {
        return perifericos.atualizar(TipoItem.doItemtype(itemtype), id, corpo);
    }

    @Operation(summary = "Troca o computador do periférico, ou desvincula com computadorId null",
            description = "Desvincular apaga só a ligação no GLPI; o periférico continua lá.")
    @PutMapping("/perifericos/{id}/vinculo")
    public PerifericoDto vincular(@PathVariable int id, @RequestParam(defaultValue = "Peripheral") String itemtype,
                                  @RequestBody JsonNode corpo) {
        return perifericos.vincular(TipoItem.doItemtype(itemtype), id, corpo);
    }

    @Operation(summary = "Tipos de periférico do GLPI (PeripheralType)")
    @GetMapping("/tipos-periferico")
    public List<ItemCadastroGlpi> tiposPeriferico() {
        return parque.tiposPeriferico();
    }

    // ---- Patrimônio ----

    @Operation(summary = "Todos os bens, sem o ruído do agente e sem os baixados, com totais",
            description = "tipo: computador, monitor, periferico, impressora ou o tipo do bem (Notebook, Mouse). "
                    + "departamento: id, nome ou \"sem\" (sala: alias da 1.13). responsavel: parte do nome. "
                    + "semPatrimonio=true/false.")
    @GetMapping("/patrimonio")
    public PatrimonioResponse patrimonio(@RequestParam(required = false) String tipo,
                                         @RequestParam(required = false) String departamento,
                                         @RequestParam(required = false) String sala,
                                         @RequestParam(required = false) String responsavel,
                                         @RequestParam(required = false) Boolean semPatrimonio) {
        return parque.patrimonio(new ParqueService.Filtro(tipo, departamento(departamento, sala), responsavel, semPatrimonio));
    }

    @Operation(summary = "A lista do Patrimônio em CSV para o Excel (UTF-8 com BOM, separador ;)")
    @GetMapping(value = "/patrimonio.csv", produces = "text/csv")
    public ResponseEntity<byte[]> patrimonioCsv(@RequestParam(required = false) String tipo,
                                                @RequestParam(required = false) String departamento,
                                                @RequestParam(required = false) String sala,
                                                @RequestParam(required = false) String responsavel,
                                                @RequestParam(required = false) Boolean semPatrimonio) {
        String csv = parque.csv(new ParqueService.Filtro(tipo, departamento(departamento, sala), responsavel, semPatrimonio));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"patrimonio.csv\"")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "Edita o patrimônio de qualquer bem (grava no GLPI) e o responsável (no portal)",
            description = "tipo: computador, monitor, periferico ou impressora. Mesmo corpo da 1.11, mais colaboradorId "
                    + "(ou responsavel, o nome: se não houver colaborador com esse nome, ele é criado), "
                    + "responsavelDocumento (CPF ou CNPJ válido) e responsavelVinculo (CLT, PJ, ESTAGIO, OUTRO), gravados "
                    + "no colaborador; ausente não muda, null apaga. Responde com a linha do item na tela Patrimônio.")
    @PutMapping("/itens/{tipo}/{id}/patrimonio")
    public PatrimonioResponse.Item salvarPatrimonio(@PathVariable String tipo, @PathVariable int id,
                                                    @RequestBody JsonNode corpo) {
        return patrimonio.salvar(TipoItem.doSlug(tipo), id, corpo);
    }

    // ---- Documentos (1.13) ----

    @Operation(summary = "Etiquetas de patrimônio com QR, em A4 Pimaco A4363/6180 (3 x 7 de 63,5 x 38,1 mm)",
            description = "itens=computador:1,periferico:5 (na ordem pedida) ou todos=true com departamento (id, nome "
                    + "ou \"sem\"; sala é alias) e tipo, como na tela Patrimônio. O QR aponta para "
                    + "{app.portal-url}/ti/item/{tipo}/{id}.")
    @GetMapping(value = "/etiquetas.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> etiquetas(@RequestParam(required = false) String itens,
                                            @RequestParam(defaultValue = "false") boolean todos,
                                            @RequestParam(required = false) String departamento,
                                            @RequestParam(required = false) String sala,
                                            @RequestParam(required = false) String tipo) {
        return pdf(documentos.etiquetas(itens, todos, departamento(departamento, sala), tipo), "etiquetas.pdf");
    }

    /** departamento, ou o parâmetro sala da 1.13 (alias por uma versão). */
    private static String departamento(String departamento, String sala) {
        return departamento != null && !departamento.isBlank() ? departamento : sala;
    }

    @Operation(summary = "Define o departamento de um item sem responsável",
            description = "{ \"departamentoId\": id | null }. Com responsável (com departamento), 409: \"O departamento "
                    + "vem do colaborador X; mude no cadastro dele\". Periférico ligado a um computador segue o "
                    + "computador (409).")
    @PutMapping("/itens/{tipo}/{id}/departamento")
    public DepartamentoResumo departamentoDoItem(@PathVariable String tipo, @PathVariable int id, @RequestBody JsonNode corpo) {
        return departamentos.definirNoItem(TipoItem.doSlug(tipo), id, corpo);
    }

    @Operation(summary = "Termo de responsabilidade do bem (num computador, com os periféricos ligados a ele)",
            description = "400 sem responsável ou sem o vínculo dele. Fica na auditoria do item: \"termo gerado por ...\".")
    @GetMapping(value = "/itens/{tipo}/{id}/termo.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> termo(@PathVariable String tipo, @PathVariable int id) {
        TipoItem t = TipoItem.doSlug(tipo);
        return pdf(documentos.termo(t, id), DocumentosTiService.nomeDoTermo(t, id));
    }

    @Operation(summary = "PDF guardado de um termo já gerado (o mesmo arquivo, byte a byte)",
            description = "404 se o termo não existe ou foi gerado antes da 1.14.1 (arquivado: false no histórico).")
    @GetMapping(value = "/termos/{id}.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> termoArquivado(@PathVariable long id) {
        DocumentosTiService.ArquivoPdf a = documentos.arquivo(id);
        return pdf(a.pdf(), a.nome());
    }

    private static ResponseEntity<byte[]> pdf(byte[] conteudo, String nome) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + nome + "\"")
                .body(conteudo);
    }

    @GetMapping("/itens/{tipo}/{id}/alteracoes")
    public List<AlteracaoDto> alteracoes(@PathVariable String tipo, @PathVariable int id) {
        return patrimonio.alteracoes(TipoItem.doSlug(tipo), id);
    }
}
