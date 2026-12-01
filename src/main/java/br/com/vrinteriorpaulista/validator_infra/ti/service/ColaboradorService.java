package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.service.UsuarioLogadoService;
import br.com.vrinteriorpaulista.validator_infra.ti.config.MigracaoTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ColaboradorRequest;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ColaboradorResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DesligamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ListaColaboradoresResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Departamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.DocumentoFiscal;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Termo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoArquivoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Bem;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Colaboradores da empresa (ti.colaborador, só no portal), com os bens sob responsabilidade lidos do GLPI. As
 * alterações do cadastro ficam na auditoria (ti.alteracao, itemtype "Colaborador"), com o documento mascarado.
 * <p>
 * Desligamento: marca o colaborador como desligado e, para cada item dele, transfere para outro colaborador ou libera
 * para o estoque (tira o responsável e muda o estado no GLPI para app.ti.estado-estoque). Cada passo que deu certo
 * fica na auditoria na hora; uma falha do GLPI no meio deixa o colaborador ativo, com os itens que faltam, para
 * tentar de novo.
 */
@Service
public class ColaboradorService {

    static final String ESTOQUE = "ESTOQUE";
    private static final String COLABORADOR = PatrimonioService.ITEMTYPE_COLABORADOR;

    private final GlpiClient glpi;
    private final TiService tiService;
    private final DocumentosTiService documentos;
    private final ColaboradorRepository repo;
    private final ResponsavelRepository responsaveis;
    private final DepartamentoRepository departamentos;
    private final TermoRepository termos;
    private final TermoArquivoRepository arquivos;
    private final Validator validador;
    private final AlteracaoRepository alteracoes;
    private final UsuarioLogadoService usuarioLogado;
    private final TransactionTemplate transacao;
    private final String estadoEstoque;
    private final Clock clock;

    public ColaboradorService(GlpiClient glpi, TiService tiService, DocumentosTiService documentos, ColaboradorRepository repo,
                              ResponsavelRepository responsaveis, DepartamentoRepository departamentos,
                              TermoRepository termos, TermoArquivoRepository arquivos, Validator validador,
                              AlteracaoRepository alteracoes, UsuarioLogadoService usuarioLogado,
                              PlatformTransactionManager transacoes,
                              @Value("${app.ti.estado-estoque:Estoque}") String estadoEstoque,
                              @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso) {
        this.glpi = glpi;
        this.tiService = tiService;
        this.documentos = documentos;
        this.repo = repo;
        this.responsaveis = responsaveis;
        this.departamentos = departamentos;
        this.termos = termos;
        this.arquivos = arquivos;
        this.validador = validador;
        this.alteracoes = alteracoes;
        this.usuarioLogado = usuarioLogado;
        this.transacao = new TransactionTemplate(transacoes);
        this.estadoEstoque = estadoEstoque.trim();
        this.clock = Clock.system(ZoneId.of(fuso));
    }

    /** Filtros da lista; null = sem filtro. departamento: id, nome ou "sem". */
    public record Filtro(String busca, String vinculo, String departamento, Boolean semEquipamento, boolean incluirDesligados) {}

    // ---- Leitura ----

    public ListaColaboradoresResponse listar(Filtro f) {
        glpi.exigirConfiguracao();
        Vinculo vinculo = f.vinculo() == null || f.vinculo().isBlank() ? null : Vinculo.de(f.vinculo(), "vinculo");
        Bens bens = bens();
        Map<Long, Departamento> deps = departamentos();
        List<ColaboradorResponse> base = repo.findAll().stream()
                .filter(c -> f.incluirDesligados() || c.isAtivo())
                .filter(c -> casaBusca(c, f.busca()))
                .filter(c -> f.departamento() == null || f.departamento().isBlank()
                        || ParqueService.doDepartamento(departamentoResumo(c, deps), f.departamento()))
                .map(c -> resposta(c, deps, bens, null))
                .sorted(Comparator.comparing((ColaboradorResponse c) -> c.departamento() == null ? "￿" : c.departamento().nome(),
                                String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ColaboradorResponse::nome, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<String, Integer> porVinculo = new LinkedHashMap<>();
        for (Vinculo v : Vinculo.values()) {
            int n = (int) base.stream().filter(c -> c.vinculo() == v).count();
            if (n > 0) porVinculo.put(v.name(), n);
        }
        int semVinculo = (int) base.stream().filter(c -> c.vinculo() == null).count();
        if (semVinculo > 0) porVinculo.put(ListaColaboradoresResponse.chave(null), semVinculo);
        int com = (int) base.stream().filter(c -> c.quantidadeItens() > 0).count();
        BigDecimal valor = base.stream().map(ColaboradorResponse::valorTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<ColaboradorResponse> itens = base.stream()
                .filter(c -> vinculo == null || c.vinculo() == vinculo)
                .filter(c -> f.semEquipamento() == null || f.semEquipamento() == (c.quantidadeItens() == 0))
                .toList();
        return new ListaColaboradoresResponse(bens.fonteDisponivel(),
                new ListaColaboradoresResponse.Totais(base.size(), com, base.size() - com, valor, porVinculo), itens);
    }

    public ColaboradorResponse buscar(long id) {
        glpi.exigirConfiguracao();
        Colaborador c = carregar(id);
        return resposta(c, departamentos(), bens(), termosDe(id));
    }

    // ---- Cadastro ----

    public ColaboradorResponse criar(ColaboradorRequest dados) {
        glpi.exigirConfiguracao();
        String login = usuarioLogado.atual().login();
        Instant agora = clock.instant();
        Colaborador c = transacao.execute(s -> {
            Colaborador novo = new Colaborador(null, agora);
            List<String[]> mudancas = aplicar(novo, dados, true);
            Colaborador salvo = repo.save(novo);
            int cid = Math.toIntExact(salvo.getId());
            alteracoes.save(new Alteracao(COLABORADOR, cid, "cadastro", null, salvo.getNome(), login, agora));
            mudancas.stream().filter(m -> !m[0].equals("nome"))
                    .forEach(m -> alteracoes.save(new Alteracao(COLABORADOR, cid, m[0], m[1], m[2], login, agora)));
            return salvo;
        });
        return buscar(c.getId());
    }

    /**
     * PUT parcial, como o do patrimônio: campo ausente não muda, null explícito (ou texto vazio) apaga. nome não pode
     * ser apagado; ativo null também não muda.
     */
    public ColaboradorResponse atualizar(long id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        if (corpo == null || !corpo.isObject()) throw new IllegalArgumentException("O corpo deve ser um objeto JSON");
        String login = usuarioLogado.atual().login();
        Instant agora = clock.instant();
        transacao.executeWithoutResult(s -> {
            Colaborador c = carregar(id);
            ColaboradorRequest dados = mesclar(c, corpo);
            validar(dados);
            boolean desativando = c.isAtivo() && Boolean.FALSE.equals(dados.ativo());
            if (desativando && responsaveis.countByColaboradorId(id) > 0) {
                throw new IllegalStateException("Para desligar quem tem itens, use o desligamento (POST /api/ti/colaboradores/"
                        + id + "/desligar)");
            }
            List<String[]> mudancas = aplicar(c, dados, false);
            if (mudancas.isEmpty()) return;
            c.setAlteradoEm(agora);
            repo.save(c);
            mudancas.forEach(m -> alteracoes.save(new Alteracao(COLABORADOR, Math.toIntExact(id), m[0], m[1], m[2], login, agora)));
        });
        return buscar(id);
    }

    /** Só sem itens vinculados; com itens, 409. Os termos gerados ficam no histórico (com o nome). */
    public void apagar(long id) {
        glpi.exigirConfiguracao();
        String login = usuarioLogado.atual().login();
        transacao.executeWithoutResult(s -> {
            Colaborador c = carregar(id);
            long n = responsaveis.countByColaboradorId(id);
            if (n > 0) {
                throw new IllegalStateException(n == 1 ? "Devolva ou transfira o 1 item antes"
                        : "Devolva ou transfira os " + n + " itens antes");
            }
            repo.delete(c);
            alteracoes.save(new Alteracao(COLABORADOR, Math.toIntExact(id), "excluido", c.getNome(), null, login, clock.instant()));
        });
    }

    // ---- Desligamento ----

    /** { "data": "2026-12-01", "destinoItens": "ESTOQUE" | colaboradorId }. data ausente = hoje. */
    public DesligamentoResponse desligar(long id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        if (corpo == null || !corpo.isObject()) {
            throw new IllegalArgumentException("Envie { \"data\": \"AAAA-MM-DD\", \"destinoItens\": \"ESTOQUE\" ou o id do colaborador }");
        }
        for (String campo : corpo.propertyNames()) {
            if (!campo.equals("data") && !campo.equals("destinoItens")) {
                throw new IllegalArgumentException("Campo desconhecido: " + campo);
            }
        }
        LocalDate data = lerData(corpo.get("data"));
        Colaborador c = carregar(id);
        if (!c.isAtivo()) {
            throw new IllegalStateException("O colaborador " + c.getNome() + " já foi desligado em "
                    + PatrimonioService.formatar(c.getDesligadoEm()));
        }
        Colaborador destino = lerDestino(corpo.get("destinoItens"), c);
        String login = usuarioLogado.atual().login();

        List<Responsavel> doColaborador = responsaveis.findByColaboradorId(id);
        Map<String, Bem> noGlpi = new HashMap<>();
        Integer estoqueId = null;
        if (!doColaborador.isEmpty()) {
            for (Bem b : tiService.situacao().parque().bens()) {
                noGlpi.put(b.item().tipoItem().itemtype() + "#" + b.item().id(), b);
            }
            if (destino == null) {
                estoqueId = estadoEstoqueId();
            }
        }
        List<DesligamentoResponse.Movimento> movimentos = new ArrayList<>();
        for (Responsavel r : doColaborador) {
            Bem bem = noGlpi.get(r.getItemtype() + "#" + r.getGlpiId());
            String nome = bem != null ? bem.item().nome() : null;
            Instant agora = clock.instant();
            if (destino != null) {
                transacao.executeWithoutResult(s -> {
                    alteracoes.save(new Alteracao(r.getItemtype(), r.getGlpiId(), "responsavel", c.getNome(), destino.getNome(), login, agora));
                    if (!Objects.equals(r.getDesde(), data)) {
                        alteracoes.save(new Alteracao(r.getItemtype(), r.getGlpiId(), "responsavelDesde",
                                PatrimonioService.formatar(r.getDesde()), PatrimonioService.formatar(data), login, agora));
                    }
                    r.setColaboradorId(destino.getId());
                    r.setDesde(data);
                    r.setAlteradoPor(login);
                    r.setAlteradoEm(agora);
                    responsaveis.save(r);
                });
                movimentos.add(new DesligamentoResponse.Movimento(r.getItemtype(), r.getGlpiId(), nome, COLABORADOR.toUpperCase(Locale.ROOT),
                        destino.getId(), destino.getNome(), null));
                continue;
            }
            String estadoAntes = bem != null ? bem.item().estado() : null;
            if (bem != null && !estadoEstoque.equalsIgnoreCase(estadoAntes == null ? "" : estadoAntes)) {
                gravarEstado(r.getItemtype(), r.getGlpiId(), estoqueId);
                alteracoes.save(new Alteracao(r.getItemtype(), r.getGlpiId(), "estado", estadoAntes, estadoEstoque, login, agora));
            }
            transacao.executeWithoutResult(s -> {
                alteracoes.save(new Alteracao(r.getItemtype(), r.getGlpiId(), "responsavel", c.getNome(), null, login, agora));
                responsaveis.delete(r);
            });
            movimentos.add(new DesligamentoResponse.Movimento(r.getItemtype(), r.getGlpiId(), nome, ESTOQUE, null, null, estadoAntes));
        }
        transacao.executeWithoutResult(s -> {
            Colaborador atual = carregar(id);
            atual.setAtivo(false);
            atual.setDesligadoEm(data);
            atual.setAlteradoEm(clock.instant());
            repo.save(atual);
            String para = PatrimonioService.formatar(data) + " · " + movimentos.size()
                    + (movimentos.size() == 1 ? " item " : " itens ")
                    + (destino != null ? "transferido(s) para " + destino.getNome() : "liberado(s) para o estoque");
            alteracoes.save(new Alteracao(COLABORADOR, Math.toIntExact(id), "desligado", null, para, login, clock.instant()));
        });
        return new DesligamentoResponse(buscar(id), movimentos);
    }

    private Colaborador lerDestino(JsonNode v, Colaborador origem) {
        if (v == null || v.isNull()) {
            throw new IllegalArgumentException("Informe destinoItens: \"ESTOQUE\" ou o id do colaborador que recebe os itens");
        }
        if (v.isString() && v.stringValue().trim().equalsIgnoreCase(ESTOQUE)) {
            return null;
        }
        long destinoId;
        if (v.isIntegralNumber()) {
            destinoId = v.asLong();
        } else if (v.isString() && v.stringValue().trim().matches("\\d{1,18}")) {
            destinoId = Long.parseLong(v.stringValue().trim());
        } else {
            throw new IllegalArgumentException("destinoItens deve ser \"ESTOQUE\" ou o id do colaborador que recebe os itens");
        }
        if (destinoId == origem.getId()) {
            throw new IllegalArgumentException("O destino dos itens não pode ser o próprio colaborador desligado");
        }
        Colaborador destino = repo.findById(destinoId)
                .orElseThrow(() -> new IllegalArgumentException("Colaborador " + destinoId + " não existe"));
        if (!destino.isAtivo()) {
            throw new IllegalArgumentException("O colaborador " + destino.getNome() + " está desligado");
        }
        return destino;
    }

    private LocalDate lerData(JsonNode v) {
        if (v == null || v.isNull()) return LocalDate.now(clock);
        try {
            return LocalDate.parse(v.asString(""));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("data deve ser uma data no formato AAAA-MM-DD");
        }
    }

    /** O id do estado de estoque no GLPI, por nome; 400 se não existir, antes de mexer em qualquer item. */
    private int estadoEstoqueId() {
        for (JsonNode s : MapeadorGlpi.itens(glpi.estados().dados())) {
            String nome = MapeadorGlpi.texto(s, "name");
            String completo = MapeadorGlpi.texto(s, "completename");
            if (s.path("id").asInt(0) > 0 && (estadoEstoque.equalsIgnoreCase(nome) || estadoEstoque.equalsIgnoreCase(completo))) {
                return s.path("id").asInt();
            }
        }
        throw new IllegalArgumentException("O estado \"" + estadoEstoque + "\" não existe no GLPI. Crie o estado ou ajuste "
                + "app.ti.estado-estoque");
    }

    private void gravarEstado(String itemtype, int id, int estadoId) {
        try {
            if (TipoItem.COMPUTADOR.itemtype().equals(itemtype)) {
                glpi.atualizarComputador(id, Map.of("states_id", estadoId));
            } else {
                glpi.atualizarItem(itemtype, id, Map.of("states_id", estadoId));
            }
        } finally {
            if (TipoItem.COMPUTADOR.itemtype().equals(itemtype)) glpi.invalidar(id);
            else glpi.invalidarItem(itemtype, id);
        }
    }

    // ---- Termo ----

    public byte[] termo(long id) {
        glpi.exigirConfiguracao();
        Colaborador c = carregar(id);
        List<Bem> bens = ParqueService.doColaborador(tiService.situacao().parque(), id);
        DepartamentoResumo d = departamentoResumo(c, departamentos());
        return documentos.termoDoColaborador(c, d != null ? d.nome() : null, bens);
    }

    // ---- Montagem ----

    /** Os bens do parque com os alertas; com o GLPI fora, null (os itens saem só de ti.responsavel). */
    private record Bens(TiService.Situacao situacao) {

        boolean fonteDisponivel() {
            return situacao != null && situacao.fonteDisponivel();
        }
    }

    private Bens bens() {
        try {
            return new Bens(tiService.situacao());
        } catch (ServicoIndisponivelException e) {
            return new Bens(null);
        }
    }

    private ColaboradorResponse resposta(Colaborador c, Map<Long, Departamento> deps, Bens bens,
                                         List<ColaboradorResponse.TermoGerado> termosGerados) {
        List<ColaboradorResponse.Item> itens = new ArrayList<>();
        if (bens.situacao() != null) {
            for (Bem b : ParqueService.doColaborador(bens.situacao().parque(), c.getId())) {
                List<AlertaTi> avisos = bens.situacao().de(b);
                itens.add(new ColaboradorResponse.Item(b.item().tipoItem().itemtype(), b.item().tipoItem().slug(), b.item().id(),
                        b.item().tipo(), b.item().nome(), b.item().patrimonio(), b.item().estado(), RegrasAlerta.status(avisos),
                        avisos, b.aquisicao() != null ? b.aquisicao().valor() : null, b.herdado(),
                        b.item().tipoItem() == TipoItem.COMPUTADOR ? null : b.computador()));
            }
        } else {
            for (Responsavel r : responsaveis.findByColaboradorId(c.getId())) {
                TipoItem t = TipoItem.doItemtype(r.getItemtype());
                itens.add(new ColaboradorResponse.Item(r.getItemtype(), t.slug(), r.getGlpiId(), null, null, null, null, null,
                        List.of(), null, false, null));
            }
        }
        BigDecimal valor = itens.stream().map(ColaboradorResponse.Item::valor).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        StatusEquipamento pior = itens.stream().map(ColaboradorResponse.Item::status).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(StatusEquipamento.OK);
        Departamento d = c.getDepartamentoId() == null ? null : deps.get(c.getDepartamentoId());
        return new ColaboradorResponse(c.getId(), c.getNome(), c.getCargo(),
                d == null ? null : new ColaboradorResponse.Departamento(d.getId(), d.getNome(), d.getCor()),
                c.getEmail(), c.getTelefone(), c.getWhatsapp(), c.getRamal(), c.getVinculo(),
                DocumentoFiscal.mascarar(c.getDocumento()), DocumentoFiscal.tipo(c.getDocumento()), c.getInicio(), c.isAtivo(),
                c.getDesligadoEm(), c.getObservacao(), c.getCriadoEm(), c.getAlteradoEm(), List.copyOf(itens), itens.size(),
                valor, pior, termosGerados);
    }

    private List<ColaboradorResponse.TermoGerado> termosDe(long id) {
        List<Termo> lista = termos.findByColaboradorIdOrderByGeradoEmDescIdDesc(id);
        java.util.Set<Long> arquivados = lista.isEmpty() ? java.util.Set.of()
                : arquivos.arquivados(lista.stream().map(Termo::getId).toList());
        return lista.stream()
                .map(t -> new ColaboradorResponse.TermoGerado(t.getId(), t.getEscopo().name(),
                        LocalDateTime.ofInstant(t.getGeradoEm(), clock.getZone()), t.getGeradoPor(), t.getGeradoPorNome(),
                        arquivados.contains(t.getId()), t.getItens().stream().map(ColaboradorService::termoItem).toList()))
                .toList();
    }

    private static ColaboradorResponse.TermoItem termoItem(Termo.Item i) {
        return new ColaboradorResponse.TermoItem(i.getItemtype(), i.getGlpiId(), i.getTipo(), i.getNome(), i.getPatrimonio(),
                i.getValor());
    }

    private Map<Long, Departamento> departamentos() {
        return departamentos.findAll().stream().collect(Collectors.toMap(Departamento::getId, Function.identity()));
    }

    private static DepartamentoResumo departamentoResumo(Colaborador c, Map<Long, Departamento> deps) {
        Departamento d = c.getDepartamentoId() == null ? null : deps.get(c.getDepartamentoId());
        return d == null ? null : new DepartamentoResumo(d.getId(), d.getNome(), d.getCor(), DepartamentoResumo.Origem.COLABORADOR);
    }

    /** nome, cargo, e-mail, telefone, WhatsApp e ramal (os números também só pelos dígitos). */
    private static boolean casaBusca(Colaborador c, String busca) {
        if (busca == null || busca.isBlank()) return true;
        String termo = ParqueService.normal(busca);
        String digitos = busca.replaceAll("\\D", "");
        for (String campo : new String[]{c.getNome(), c.getCargo(), c.getEmail(), c.getTelefone(), c.getWhatsapp(), c.getRamal()}) {
            if (campo == null) continue;
            if (ParqueService.normal(campo).contains(termo)) return true;
            if (digitos.length() >= 3 && campo.replaceAll("\\D", "").contains(digitos)) return true;
        }
        return false;
    }

    /**
     * Aplica o pedido e devolve as mudanças (campo, de, para) para a auditoria; o documento vai mascarado.
     */
    private List<String[]> aplicar(Colaborador c, ColaboradorRequest d, boolean novo) {
        String documento = vazio(d.documento()) == null ? null : DocumentoFiscal.normalizar(d.documento(), "documento");
        Vinculo vinculo = vazio(d.vinculo()) == null ? null : Vinculo.de(d.vinculo(), "vinculo");
        Long departamentoId = d.departamentoId();
        if (departamentoId != null && !departamentos.existsById(departamentoId)) {
            throw new IllegalArgumentException("Departamento " + departamentoId + " não existe");
        }
        boolean ativo = d.ativo() == null || d.ativo();
        List<String[]> m = new ArrayList<>();
        mudar(m, "nome", c.getNome(), MigracaoTi.nomeLimpo(d.nome()), c::setNome);
        mudar(m, "cargo", c.getCargo(), vazio(d.cargo()), c::setCargo);
        if (!Objects.equals(c.getDepartamentoId(), departamentoId)) {
            m.add(new String[]{"departamento", nomeDepartamento(c.getDepartamentoId()), nomeDepartamento(departamentoId)});
            c.setDepartamentoId(departamentoId);
        }
        mudar(m, "email", c.getEmail(), vazio(d.email()), c::setEmail);
        mudar(m, "telefone", c.getTelefone(), vazio(d.telefone()), c::setTelefone);
        mudar(m, "whatsapp", c.getWhatsapp(), vazio(d.whatsapp()), c::setWhatsapp);
        mudar(m, "ramal", c.getRamal(), vazio(d.ramal()), c::setRamal);
        if (c.getVinculo() != vinculo) {
            m.add(new String[]{"vinculo", c.getVinculo() == null ? null : c.getVinculo().name(), vinculo == null ? null : vinculo.name()});
            c.setVinculo(vinculo);
        }
        if (!Objects.equals(c.getDocumento(), documento)) {
            m.add(new String[]{"documento", DocumentoFiscal.mascarar(c.getDocumento()), DocumentoFiscal.mascarar(documento)});
            c.setDocumento(documento);
        }
        if (!Objects.equals(c.getInicio(), d.inicio())) {
            m.add(new String[]{"inicio", PatrimonioService.formatar(c.getInicio()), PatrimonioService.formatar(d.inicio())});
            c.setInicio(d.inicio());
        }
        mudar(m, "observacao", c.getObservacao(), vazio(d.observacao()), c::setObservacao);
        if (novo) {
            c.setAtivo(ativo);
        } else if (c.isAtivo() != ativo) {
            m.add(new String[]{"ativo", String.valueOf(c.isAtivo()), String.valueOf(ativo)});
            c.setAtivo(ativo);
            c.setDesligadoEm(ativo ? null : LocalDate.now(clock));
        }
        return m;
    }

    /** O cadastro atual com os campos presentes no corpo por cima. */
    static ColaboradorRequest mesclar(Colaborador c, JsonNode corpo) {
        Long departamentoId = c.getDepartamentoId();
        if (corpo.has("departamentoId")) {
            JsonNode v = corpo.get("departamentoId");
            if (v.isNull()) departamentoId = null;
            else if (v.isIntegralNumber()) departamentoId = v.asLong();
            else throw new IllegalArgumentException("departamentoId deve ser um número");
        }
        LocalDate inicio = c.getInicio();
        if (corpo.has("inicio")) {
            JsonNode v = corpo.get("inicio");
            if (v.isNull()) inicio = null;
            else {
                try {
                    inicio = v.isString() && !v.stringValue().isBlank() ? LocalDate.parse(v.stringValue().trim()) : null;
                } catch (DateTimeParseException e) {
                    throw new IllegalArgumentException("inicio deve ser uma data AAAA-MM-DD");
                }
                if (inicio == null && !v.isString()) throw new IllegalArgumentException("inicio deve ser uma data AAAA-MM-DD");
            }
        }
        boolean ativo = c.isAtivo();
        if (corpo.has("ativo") && !corpo.get("ativo").isNull()) {
            if (!corpo.get("ativo").isBoolean()) throw new IllegalArgumentException("ativo deve ser true ou false");
            ativo = corpo.get("ativo").booleanValue();
        }
        return new ColaboradorRequest(texto(corpo, "nome", c.getNome()), texto(corpo, "cargo", c.getCargo()), departamentoId,
                texto(corpo, "email", c.getEmail()), texto(corpo, "telefone", c.getTelefone()),
                texto(corpo, "whatsapp", c.getWhatsapp()), texto(corpo, "ramal", c.getRamal()),
                texto(corpo, "vinculo", c.getVinculo() == null ? null : c.getVinculo().name()),
                texto(corpo, "documento", c.getDocumento()), inicio, ativo, texto(corpo, "observacao", c.getObservacao()));
    }

    private static String texto(JsonNode corpo, String campo, String atual) {
        if (!corpo.has(campo)) return atual;
        JsonNode v = corpo.get(campo);
        if (v.isNull()) return null;
        if (!v.isString()) throw new IllegalArgumentException(campo + " deve ser texto");
        return v.stringValue();
    }

    private void validar(ColaboradorRequest dados) {
        var erros = validador.validate(dados);
        if (!erros.isEmpty()) {
            ConstraintViolation<ColaboradorRequest> e = erros.stream()
                    .min(Comparator.comparing(v -> v.getPropertyPath().toString())).orElseThrow();
            throw new IllegalArgumentException(e.getPropertyPath() + ": " + e.getMessage());
        }
    }

    private String nomeDepartamento(Long id) {
        return id == null ? null : departamentos.findById(id).map(Departamento::getNome).orElse("#" + id);
    }

    private static void mudar(List<String[]> m, String campo, String de, String para, Consumer<String> set) {
        if (!Objects.equals(de, para)) {
            m.add(new String[]{campo, de, para});
            set.accept(para);
        }
    }

    private static String vazio(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private Colaborador carregar(long id) {
        return repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Colaborador não encontrado"));
    }
}
