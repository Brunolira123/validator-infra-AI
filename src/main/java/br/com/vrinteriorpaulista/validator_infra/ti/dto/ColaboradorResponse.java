package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.ComputadorRef;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Colaborador com os bens sob responsabilidade. Contatos e documento só para ADMIN e DIRETORIA (como todo o módulo);
 * o documento sai sempre mascarado (o completo só vai para o termo em PDF).
 *
 * @param documentoTipo CPF ou CNPJ; null sem documento
 * @param itens         os bens dele e os periféricos ligados aos computadores dele sem responsável próprio
 *                      (herdado=true); sem ocultos, baixados e celular em MTP
 * @param valorTotal    soma do valor dos itens (os sem valor não contam)
 * @param alertas       o pior status entre os itens (OK sem itens ou sem alerta)
 * @param termos        só no GET /{id}: termos gerados, do mais novo para o mais antigo
 */
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record ColaboradorResponse(long id, String nome, String cargo, Departamento departamento, String email,
                                  String telefone, String whatsapp, String ramal, Vinculo vinculo, String documento,
                                  String documentoTipo, LocalDate inicio, boolean ativo, LocalDate desligadoEm,
                                  String observacao, Instant criadoEm, Instant alteradoEm, List<Item> itens,
                                  int quantidadeItens, BigDecimal valorTotal, StatusEquipamento alertas,
                                  List<TermoGerado> termos) {

    public record Departamento(Long id, String nome, String cor) {}

    /**
     * @param tipoItem slug para /api/ti/itens/{tipo}/{id}: computador, monitor, periferico, impressora
     * @param tipo     tipo do bem: Notebook, Desktop, Monitor, Mouse...
     * @param estado   estado no GLPI (Em uso, Estoque...)
     * @param status   o pior alerta do item
     * @param avisos   os alertas do item (disco cheio, sem coleta, sem patrimônio...)
     * @param herdado  periférico ligado a um computador do colaborador, sem responsável próprio
     * @param computador num periférico, o computador a que está ligado
     */
    public record Item(String itemtype, String tipoItem, int id, String tipo, String nome, String patrimonio, String estado,
                       StatusEquipamento status, List<AlertaTi> avisos, BigDecimal valor, boolean herdado,
                       ComputadorRef computador) {}

    /**
     * @param escopo     COLABORADOR (todos os itens) ou ITEM (o termo de um bem)
     * @param arquivado  true se o PDF ficou guardado (1.14.1 em diante): GET /api/ti/termos/{id}.pdf
     * @param geradoEm   horário de São Paulo
     * @param geradoPor  login de quem gerou
     */
    public record TermoGerado(long id, String escopo, LocalDateTime geradoEm, String geradoPor, String geradoPorNome,
                              boolean arquivado, List<TermoItem> itens) {}

    public record TermoItem(String itemtype, Integer id, String tipo, String nome, String patrimonio, BigDecimal valor) {}
}
