package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.service.UsuarioLogadoService;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlteracaoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.TipoEvento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ItemCadastroGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PatrimonioResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.config.MigracaoTi;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.DocumentoFiscal;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Edição do patrimônio pelo portal, para qualquer bem do GLPI (computador, monitor, periférico, impressora).
 * Patrimônio (otherserial), estado e aquisição (infocom) são gravados no GLPI; responsável fica no portal, por
 * (itemtype, id), com documento (CPF/CNPJ validado, só dígitos) e vínculo. Campo ausente no corpo não muda; null
 * explícito apaga. Celular plugado no USB (MTP) nunca vira
 * patrimônio: cadastre o celular corporativo como periférico.
 * <p>
 * Ordem: valida tudo, grava o computador no GLPI, depois a infocom, depois o responsável no portal. Cada passo que
 * deu certo entra na auditoria (ti.alteracao) na hora, então uma falha no meio deixa registrado o que já mudou.
 */
@Service
public class PatrimonioService {

    static final int MAX_FORNECEDORES = 20;

    private static final Set<String> CAMPOS_RAIZ = Set.of("patrimonio", "estadoId", "colaboradorId", "responsavel",
            "responsavelDesde", "responsavelObservacao", "responsavelDocumento", "responsavelVinculo", "aquisicao");

    /** itemtype das linhas de auditoria de um colaborador (glpi_id = id do colaborador). */
    public static final String ITEMTYPE_COLABORADOR = "Colaborador";
    private static final Set<String> CAMPOS_AQUISICAO = Set.of("dataCompra", "fornecedor", "notaFiscal", "valor",
            "garantiaInicio", "garantiaMeses", "garantiaVitalicia");

    /** Campo da auditoria: rótulo para a linha do tempo e tipo do evento. */
    private record Rotulo(String texto, TipoEvento tipo) {}

    private static final Map<String, Rotulo> ROTULOS = Map.ofEntries(
            Map.entry("patrimonio", new Rotulo("Patrimônio", TipoEvento.PATRIMONIO)),
            Map.entry("estado", new Rotulo("Estado", TipoEvento.PATRIMONIO)),
            Map.entry("responsavel", new Rotulo("Responsável", TipoEvento.USUARIO)),
            Map.entry("responsavelDesde", new Rotulo("Responsável desde", TipoEvento.USUARIO)),
            Map.entry("responsavelObservacao", new Rotulo("Observação do responsável", TipoEvento.USUARIO)),
            Map.entry("responsavelDocumento", new Rotulo("Documento do responsável", TipoEvento.USUARIO)),
            Map.entry("responsavelVinculo", new Rotulo("Vínculo do responsável", TipoEvento.USUARIO)),
            Map.entry("aquisicao.dataCompra", new Rotulo("Data de compra", TipoEvento.PATRIMONIO)),
            Map.entry("aquisicao.fornecedor", new Rotulo("Fornecedor", TipoEvento.PATRIMONIO)),
            Map.entry("aquisicao.notaFiscal", new Rotulo("Nota fiscal", TipoEvento.PATRIMONIO)),
            Map.entry("aquisicao.valor", new Rotulo("Valor", TipoEvento.PATRIMONIO)),
            Map.entry("aquisicao.garantiaInicio", new Rotulo("Início da garantia", TipoEvento.PATRIMONIO)),
            Map.entry("aquisicao.garantia", new Rotulo("Garantia", TipoEvento.PATRIMONIO)),
            Map.entry("cadastro", new Rotulo("Cadastrado no portal", TipoEvento.PATRIMONIO)),
            Map.entry("termo", new Rotulo("Termo de responsabilidade", TipoEvento.USUARIO)),
            Map.entry("departamento", new Rotulo("Departamento", TipoEvento.PATRIMONIO)),
            Map.entry("nome", new Rotulo("Nome", TipoEvento.PATRIMONIO)),
            Map.entry("tipo", new Rotulo("Tipo", TipoEvento.PATRIMONIO)),
            Map.entry("fabricante", new Rotulo("Fabricante", TipoEvento.PATRIMONIO)),
            Map.entry("modelo", new Rotulo("Modelo", TipoEvento.PATRIMONIO)),
            Map.entry("serie", new Rotulo("Número de série", TipoEvento.PATRIMONIO)),
            Map.entry("computador", new Rotulo("Computador", TipoEvento.PATRIMONIO)));

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final GlpiClient glpi;
    private final TiService tiService;
    private final ParqueService parque;
    private final ResponsavelRepository responsaveis;
    private final ColaboradorRepository colaboradores;
    private final AlteracaoRepository alteracoes;
    private final UsuarioLogadoService usuarioLogado;
    private final TransactionTemplate transacao;
    private final Clock clock;

    public PatrimonioService(GlpiClient glpi, TiService tiService, ParqueService parque, ResponsavelRepository responsaveis,
                             ColaboradorRepository colaboradores, AlteracaoRepository alteracoes,
                             UsuarioLogadoService usuarioLogado, PlatformTransactionManager transacoes,
                             @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso) {
        this.glpi = glpi;
        this.tiService = tiService;
        this.parque = parque;
        this.responsaveis = responsaveis;
        this.colaboradores = colaboradores;
        this.alteracoes = alteracoes;
        this.usuarioLogado = usuarioLogado;
        this.transacao = new TransactionTemplate(transacoes);
        this.clock = Clock.system(ZoneId.of(fuso));
    }

    static String rotulo(String campo) {
        Rotulo r = ROTULOS.get(campo);
        return r != null ? r.texto() : campo;
    }

    static TipoEvento tipoEvento(String campo) {
        Rotulo r = ROTULOS.get(campo);
        return r != null ? r.tipo() : TipoEvento.OUTRO;
    }

    // ---- Cadastros do GLPI ----

    /** Estados que podem ser usados em computador, por nome. */
    public List<ItemCadastroGlpi> estados() {
        return estados(TipoItem.COMPUTADOR);
    }

    /** Estados que podem ser usados no tipo de item (is_visible_computer, is_visible_peripheral...), por nome. */
    public List<ItemCadastroGlpi> estados(TipoItem tipo) {
        glpi.exigirConfiguracao();
        String visivel = tipo.campoEstadoVisivel();
        return MapeadorGlpi.itens(glpi.estados().dados()).stream()
                .filter(s -> !s.has(visivel) || s.path(visivel).asInt(1) != 0)
                .map(s -> new ItemCadastroGlpi(s.path("id").asInt(), nomeDoCadastro(s)))
                .filter(s -> s.id() > 0 && s.nome() != null)
                .sorted(Comparator.comparing(ItemCadastroGlpi::nome, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Até 20 fornecedores cujo nome contém a busca (sem maiúsculas nem acentos); sem busca, os primeiros 20. */
    public List<ItemCadastroGlpi> fornecedores(String busca) {
        glpi.exigirConfiguracao();
        String termo = busca == null ? "" : ClassificadorSoftware.semAcento(busca.trim()).toLowerCase(Locale.ROOT);
        return MapeadorGlpi.itens(glpi.fornecedores().dados()).stream()
                .filter(f -> f.path("is_deleted").asInt(0) != 1)
                .map(f -> new ItemCadastroGlpi(f.path("id").asInt(), MapeadorGlpi.texto(f, "name")))
                .filter(f -> f.id() > 0 && f.nome() != null)
                .filter(f -> termo.isEmpty() || ClassificadorSoftware.semAcento(f.nome()).toLowerCase(Locale.ROOT).contains(termo))
                .sorted(Comparator.comparing(ItemCadastroGlpi::nome, String.CASE_INSENSITIVE_ORDER))
                .limit(MAX_FORNECEDORES)
                .toList();
    }

    public List<AlteracaoDto> alteracoes(int id) {
        return alteracoes(TipoItem.COMPUTADOR, id);
    }

    public List<AlteracaoDto> alteracoes(TipoItem tipo, int id) {
        glpi.exigirConfiguracao();
        return alteracoes.findByItemtypeAndGlpiIdOrderByEmDescIdDesc(tipo.itemtype(), id).stream()
                .map(a -> new AlteracaoDto(a.getId(), a.getCampo(), a.getDe(), a.getPara(), a.getUsuario(),
                        LocalDateTime.ofInstant(a.getEm(), clock.getZone())))
                .toList();
    }

    // ---- Edição ----

    /** Endpoint da 1.11 (computador): responde com a ficha. */
    public FichaEquipamentoResponse salvar(int id, JsonNode corpo) {
        aplicar(TipoItem.COMPUTADOR, id, corpo);
        return tiService.ficha(id, false);
    }

    /** Qualquer tipo: responde com a linha do item na tela Patrimônio. */
    public PatrimonioResponse.Item salvar(TipoItem tipo, int id, JsonNode corpo) {
        aplicar(tipo, id, corpo);
        return parque.itemPatrimonio(tipo, id);
    }

    /** Grava o patrimônio do item; usado também pelo cadastro de periféricos. */
    void aplicar(TipoItem tipo, int id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        Pedido pedido = Pedido.ler(corpo);
        String login = usuarioLogado.atual().login();
        String itemtype = tipo.itemtype();

        boolean computador_ = tipo == TipoItem.COMPUTADOR;
        JsonNode atual = computador_ ? glpi.computadorAtual(id) : glpi.itemAtual(itemtype, id); // 404 se não existe
        Responsavel responsavelAtual = responsaveis.findById(new ResponsavelId(itemtype, id)).orElse(null);
        validarResponsavel(pedido, responsavelAtual);
        if (pedido.colaboradorId().valor() != null) {
            Colaborador c = colaboradores.findById(pedido.colaboradorId().valor())
                    .orElseThrow(() -> new IllegalArgumentException("Colaborador " + pedido.colaboradorId().valor() + " não existe"));
            if (!c.isAtivo()) {
                throw new IllegalArgumentException("O colaborador " + c.getNome() + " está desligado");
            }
        }
        if (tipo == TipoItem.PERIFERICO && pedido.patrimonio().presente() && pedido.patrimonio().valor() != null
                && ClassificadorPeriferico.celularUsb(MapeadorGlpi.texto(atual, "name"), atual.path("is_dynamic").asInt(0) == 1)) {
            throw new IllegalArgumentException("Celular conectado por USB (MTP) não vira patrimônio. "
                    + "Cadastre o celular corporativo como periférico.");
        }

        // ---- Computador: otherserial e states_id ----
        Map<String, Object> computador = new LinkedHashMap<>();
        List<Alteracao> auditoriaComputador = new ArrayList<>();
        Instant agora = clock.instant();
        if (pedido.patrimonio().presente()) {
            String de = MapeadorGlpi.texto(atual, "otherserial");
            String para = pedido.patrimonio().valor();
            if (!Objects.equals(de, para)) {
                computador.put("otherserial", para == null ? "" : para);
                auditoriaComputador.add(new Alteracao(itemtype, id, "patrimonio", de, para, login, agora));
            }
        }
        if (pedido.estadoId().presente()) {
            Map<Integer, String> nomes = nomesDosEstados();
            Integer de = positivo(MapeadorGlpi.inteiro(atual, "states_id"));
            Integer para = pedido.estadoId().valor();
            if (para != null && !nomes.containsKey(para)) {
                throw new IllegalArgumentException("Estado " + para + " não existe no GLPI");
            }
            if (!Objects.equals(de, para)) {
                computador.put("states_id", para == null ? 0 : para);
                auditoriaComputador.add(new Alteracao(itemtype, id, "estado", nomeOuId(nomes, de), nomeOuId(nomes, para), login, agora));
            }
        }

        // ---- Infocom ----
        JsonNode infocom = primeiraInfocom(atual.path("_infocoms"));
        Integer infocomId = infocom != null && infocom.path("id").asInt(0) > 0 ? infocom.path("id").asInt() : null;
        Map<String, Object> campos = new LinkedHashMap<>();
        List<Alteracao> auditoriaInfocom = new ArrayList<>();
        if (pedido.aquisicao().presente()) {
            compararInfocom(itemtype, id, pedido.aquisicao().valor(), infocom, campos, auditoriaInfocom, login, agora);
        }

        try {
            if (!computador.isEmpty()) {
                if (computador_) glpi.atualizarComputador(id, computador);
                else glpi.atualizarItem(itemtype, id, computador);
                alteracoes.saveAll(auditoriaComputador);
            }
            if (!campos.isEmpty() && (infocomId != null || campos.values().stream().anyMatch(PatrimonioService::preenchido))) {
                if (computador_) glpi.gravarInfocom(id, infocomId, campos);
                else glpi.gravarInfocom(itemtype, id, infocomId, campos);
                alteracoes.saveAll(auditoriaInfocom);
            }
        } finally {
            if (computador_) glpi.invalidar(id);
            else glpi.invalidarItem(itemtype, id);
        }

        transacao.executeWithoutResult(s -> salvarResponsavel(itemtype, id, pedido, responsavelAtual, login));
    }

    /** Linha de auditoria feita fora do editor (cadastro, vínculo). */
    void auditar(String itemtype, int id, String campo, String de, String para) {
        alteracoes.save(new Alteracao(itemtype, id, campo, de, para, usuarioLogado.atual().login(), clock.instant()));
    }

    private void compararInfocom(String itemtype, int id, Aquisicao novo, JsonNode atual, Map<String, Object> campos,
                                 List<Alteracao> auditoria, String login, Instant agora) {
        JsonNode inf = atual != null ? atual : tools.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        Aquisicao apagar = Aquisicao.TUDO_NULL;
        Aquisicao a = novo != null ? novo : apagar;

        if (a.dataCompra().presente()) {
            data(inf, "buy_date", a.dataCompra().valor(), "aquisicao.dataCompra", itemtype, id, campos, auditoria, login, agora);
        }
        if (a.notaFiscal().presente()) {
            String de = MapeadorGlpi.texto(inf, "bill");
            String para = a.notaFiscal().valor();
            if (!Objects.equals(de, para)) {
                campos.put("bill", para == null ? "" : para);
                auditoria.add(new Alteracao(itemtype, id, "aquisicao.notaFiscal", de, para, login, agora));
            }
        }
        if (a.valor().presente()) {
            BigDecimal de = valor(inf);
            BigDecimal para = a.valor().valor();
            if (!(de == null ? para == null : para != null && de.compareTo(para) == 0)) {
                campos.put("value", para == null ? 0 : para);
                auditoria.add(new Alteracao(itemtype, id, "aquisicao.valor", moeda(de), moeda(para), login, agora));
            }
        }
        if (a.garantiaInicio().presente()) {
            data(inf, "warranty_date", a.garantiaInicio().valor(), "aquisicao.garantiaInicio", itemtype, id, campos, auditoria, login, agora);
        }
        if (a.garantiaMeses().presente() || a.garantiaVitalicia().presente()) {
            int de = MapeadorGlpi.inteiro(inf, "warranty_duration") == null ? 0 : MapeadorGlpi.inteiro(inf, "warranty_duration");
            int para = de;
            if (a.garantiaVitalicia().presente() && Boolean.TRUE.equals(a.garantiaVitalicia().valor())) {
                para = -1;
            } else if (a.garantiaMeses().presente()) {
                para = a.garantiaMeses().valor() == null ? 0 : a.garantiaMeses().valor();
            } else if (de == -1) {
                para = 0; // garantiaVitalicia=false sem meses: deixa de ser vitalícia
            }
            if (para != de) {
                campos.put("warranty_duration", para);
                auditoria.add(new Alteracao(itemtype, id, "aquisicao.garantia", garantia(de), garantia(para), login, agora));
            }
        }
        if (a.fornecedor().presente()) {
            Integer deId = positivo(MapeadorGlpi.inteiro(inf, "suppliers_id"));
            String deNome = deId == null ? null : nomeDoFornecedor(deId);
            String para = a.fornecedor().valor();
            if (para == null) {
                if (deId != null) {
                    campos.put("suppliers_id", 0);
                    auditoria.add(new Alteracao(itemtype, id, "aquisicao.fornecedor", deNome, null, login, agora));
                }
            } else if (deNome == null || !deNome.trim().equalsIgnoreCase(para)) {
                int paraId = glpi.fornecedorPorNome(para); // procura sem maiúsculas e cria se não achar
                if (!Objects.equals(deId, paraId)) {
                    campos.put("suppliers_id", paraId);
                    auditoria.add(new Alteracao(itemtype, id, "aquisicao.fornecedor", deNome, para, login, agora));
                }
            }
        }
    }

    private static void data(JsonNode inf, String campoGlpi, LocalDate para, String campo, String itemtype, int id,
                             Map<String, Object> campos, List<Alteracao> auditoria, String login, Instant agora) {
        LocalDate de = MapeadorGlpi.data(inf, campoGlpi);
        if (!Objects.equals(de, para)) {
            campos.put(campoGlpi, para == null ? null : para.toString());
            auditoria.add(new Alteracao(itemtype, id, campo, formatar(de), formatar(para), login, agora));
        }
    }

    private void validarResponsavel(Pedido p, Responsavel atual) {
        if (p.colaboradorId().presente() && p.responsavel().presente()) {
            throw new IllegalArgumentException("Use colaboradorId ou responsavel, não os dois");
        }
        boolean teraResponsavel = p.colaboradorId().presente() ? p.colaboradorId().valor() != null
                : p.responsavel().presente() ? p.responsavel().valor() != null : atual != null;
        if (!teraResponsavel && (informado(p.responsavelDesde()) || informado(p.responsavelObservacao())
                || informado(p.responsavelDocumento()) || informado(p.responsavelVinculo()))) {
            throw new IllegalArgumentException("Informe o responsável junto com a data, a observação, o documento ou o vínculo");
        }
    }

    private static boolean informado(Campo<?> c) {
        return c.presente() && c.valor() != null;
    }

    /**
     * O responsável aponta para um colaborador: colaboradorId, ou responsavel (texto), que acha o colaborador pelo nome
     * (sem maiúsculas nem espaços sobrando, ativo primeiro) e o cria se não existir. Documento e vínculo são do
     * colaborador: gravados nele, com a auditoria nele (o documento mascarado).
     */
    private void salvarResponsavel(String itemtype, int id, Pedido p, Responsavel atual, String login) {
        if (!p.colaboradorId().presente() && !p.responsavel().presente() && !p.responsavelDesde().presente()
                && !p.responsavelObservacao().presente() && !p.responsavelDocumento().presente()
                && !p.responsavelVinculo().presente()) {
            return;
        }
        Instant agora = clock.instant();
        List<Alteracao> auditoria = new ArrayList<>();
        boolean remover = (p.colaboradorId().presente() && p.colaboradorId().valor() == null)
                || (p.responsavel().presente() && p.responsavel().valor() == null);
        if (remover) {
            if (atual != null) {
                auditoria.add(new Alteracao(itemtype, id, "responsavel", nomeDo(atual), null, login, agora));
                if (atual.getDesde() != null) {
                    auditoria.add(new Alteracao(itemtype, id, "responsavelDesde", formatar(atual.getDesde()), null, login, agora));
                }
                if (atual.getObservacao() != null) {
                    auditoria.add(new Alteracao(itemtype, id, "responsavelObservacao", atual.getObservacao(), null, login, agora));
                }
                responsaveis.delete(atual);
            }
            alteracoes.saveAll(auditoria);
            return;
        }
        Colaborador colaborador;
        if (p.colaboradorId().presente()) {
            colaborador = colaboradores.findById(p.colaboradorId().valor()).orElseThrow();
        } else if (p.responsavel().presente()) {
            colaborador = porNomeOuNovo(p.responsavel().valor(), login, agora);
        } else {
            colaborador = atual.getColaboradorId() == null ? porNomeOuNovo(atual.getNomeLegado(), login, agora)
                    : colaboradores.findById(atual.getColaboradorId()).orElseThrow();
        }
        Responsavel r = atual != null ? atual : new Responsavel(itemtype, id, null, null, null, login, agora);
        if (!Objects.equals(r.getColaboradorId(), colaborador.getId())) {
            auditoria.add(new Alteracao(itemtype, id, "responsavel", atual == null ? null : nomeDo(atual),
                    colaborador.getNome(), login, agora));
            r.setColaboradorId(colaborador.getId());
        }
        if (p.responsavelDesde().presente() && !Objects.equals(r.getDesde(), p.responsavelDesde().valor())) {
            auditoria.add(new Alteracao(itemtype, id, "responsavelDesde", formatar(r.getDesde()), formatar(p.responsavelDesde().valor()),
                    login, agora));
            r.setDesde(p.responsavelDesde().valor());
        }
        if (p.responsavelObservacao().presente() && !Objects.equals(r.getObservacao(), p.responsavelObservacao().valor())) {
            auditoria.add(new Alteracao(itemtype, id, "responsavelObservacao", r.getObservacao(), p.responsavelObservacao().valor(),
                    login, agora));
            r.setObservacao(p.responsavelObservacao().valor());
        }
        List<Alteracao> doColaborador = new ArrayList<>();
        int cid = Math.toIntExact(colaborador.getId());
        if (p.responsavelDocumento().presente() && !Objects.equals(colaborador.getDocumento(), p.responsavelDocumento().valor())) {
            // na auditoria o documento vai mascarado, como na resposta
            doColaborador.add(new Alteracao(ITEMTYPE_COLABORADOR, cid, "documento", DocumentoFiscal.mascarar(colaborador.getDocumento()),
                    DocumentoFiscal.mascarar(p.responsavelDocumento().valor()), login, agora));
            colaborador.setDocumento(p.responsavelDocumento().valor());
        }
        if (p.responsavelVinculo().presente() && colaborador.getVinculo() != p.responsavelVinculo().valor()) {
            Vinculo para = p.responsavelVinculo().valor();
            doColaborador.add(new Alteracao(ITEMTYPE_COLABORADOR, cid, "vinculo",
                    colaborador.getVinculo() == null ? null : colaborador.getVinculo().name(), para == null ? null : para.name(),
                    login, agora));
            colaborador.setVinculo(para);
        }
        if (!doColaborador.isEmpty()) {
            colaborador.setAlteradoEm(agora);
            colaboradores.save(colaborador);
            alteracoes.saveAll(doColaborador);
        }
        if (auditoria.isEmpty()) {
            return;
        }
        r.setAlteradoPor(login);
        r.setAlteradoEm(agora);
        responsaveis.save(r);
        alteracoes.saveAll(auditoria);
    }

    private String nomeDo(Responsavel r) {
        if (r.getColaboradorId() == null) return r.getNomeLegado();
        return colaboradores.findById(r.getColaboradorId()).map(Colaborador::getNome).orElse(r.getNomeLegado());
    }

    /** Colaborador com esse nome (sem maiúsculas nem espaços sobrando; ativo primeiro, depois o menor id), ou um novo. */
    Colaborador porNomeOuNovo(String nome, String login, Instant agora) {
        String chave = MigracaoTi.chaveDoNome(nome);
        return colaboradores.findAll().stream()
                .filter(c -> MigracaoTi.chaveDoNome(c.getNome()).equals(chave))
                .min(Comparator.comparing((Colaborador c) -> !c.isAtivo()).thenComparing(Colaborador::getId))
                .orElseGet(() -> {
                    Colaborador novo = colaboradores.save(new Colaborador(MigracaoTi.nomeLimpo(nome), agora));
                    alteracoes.save(new Alteracao(ITEMTYPE_COLABORADOR, Math.toIntExact(novo.getId()), "cadastro", null,
                            novo.getNome() + " (pelo editor de patrimônio)", login, agora));
                    return novo;
                });
    }

    // ---- Apoio ----

    private Map<Integer, String> nomesDosEstados() {
        Map<Integer, String> nomes = new LinkedHashMap<>();
        for (JsonNode s : MapeadorGlpi.itens(glpi.estados().dados())) {
            if (s.path("id").asInt(0) > 0) nomes.put(s.path("id").asInt(), nomeDoCadastro(s));
        }
        return nomes;
    }

    private String nomeDoFornecedor(int id) {
        for (JsonNode f : MapeadorGlpi.itens(glpi.fornecedores().dados())) {
            if (f.path("id").asInt(0) == id) return MapeadorGlpi.texto(f, "name");
        }
        return "#" + id;
    }

    private static String nomeDoCadastro(JsonNode s) {
        String completo = MapeadorGlpi.texto(s, "completename");
        return completo != null ? completo : MapeadorGlpi.texto(s, "name");
    }

    private static String nomeOuId(Map<Integer, String> nomes, Integer id) {
        return id == null ? null : nomes.getOrDefault(id, "#" + id);
    }

    private static JsonNode primeiraInfocom(JsonNode infocoms) {
        for (JsonNode i : MapeadorGlpi.itens(infocoms)) {
            if (i.isObject()) return i;
        }
        return infocoms.isObject() && infocoms.has("id") ? infocoms : null;
    }

    private static BigDecimal valor(JsonNode inf) {
        JsonNode v = inf.get("value");
        if (v == null || v.isNull()) return null;
        try {
            BigDecimal d = v.isNumber() ? v.decimalValue() : new BigDecimal(v.asString("").trim());
            return d.signum() == 0 ? null : d;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean preenchido(Object v) {
        if (v == null) return false;
        if (v instanceof String s) return !s.isBlank();
        if (v instanceof BigDecimal d) return d.signum() != 0;
        if (v instanceof Number n) return n.intValue() != 0;
        return true;
    }

    private static Integer positivo(Integer v) {
        return v != null && v > 0 ? v : null;
    }

    static String formatar(LocalDate d) {
        return d == null ? null : d.format(DATA);
    }

    static String moeda(BigDecimal v) {
        return v == null ? null : NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR"))
                .format(v.setScale(2, RoundingMode.HALF_UP)).replace(' ', ' ');
    }

    static String garantia(int meses) {
        return meses == -1 ? "vitalícia" : meses <= 0 ? null : meses + (meses == 1 ? " mês" : " meses");
    }

    // ---- Corpo da requisição ----

    /** Valor de um campo do corpo: ausente (não muda) ou presente, com valor ou null (apaga). */
    record Campo<T>(boolean presente, T valor) {
        static <T> Campo<T> ausente() {
            return new Campo<>(false, null);
        }
    }

    record Aquisicao(Campo<LocalDate> dataCompra, Campo<String> fornecedor, Campo<String> notaFiscal,
                     Campo<BigDecimal> valor, Campo<LocalDate> garantiaInicio, Campo<Integer> garantiaMeses,
                     Campo<Boolean> garantiaVitalicia) {

        /** aquisicao: null apaga tudo. */
        static final Aquisicao TUDO_NULL = new Aquisicao(new Campo<>(true, null), new Campo<>(true, null),
                new Campo<>(true, null), new Campo<>(true, null), new Campo<>(true, null), new Campo<>(true, null),
                new Campo<>(true, false));
    }

    record Pedido(Campo<String> patrimonio, Campo<Integer> estadoId, Campo<Long> colaboradorId, Campo<String> responsavel,
                  Campo<LocalDate> responsavelDesde, Campo<String> responsavelObservacao,
                  Campo<String> responsavelDocumento, Campo<Vinculo> responsavelVinculo, Campo<Aquisicao> aquisicao) {

        static Pedido ler(JsonNode corpo) {
            if (corpo == null || !corpo.isObject()) {
                throw new IllegalArgumentException("Envie um objeto JSON com os campos a alterar");
            }
            desconhecidos(corpo, CAMPOS_RAIZ, "");
            Campo<Aquisicao> aquisicao = Campo.ausente();
            if (corpo.has("aquisicao")) {
                JsonNode a = corpo.get("aquisicao");
                if (a.isNull()) {
                    aquisicao = new Campo<>(true, null);
                } else if (!a.isObject()) {
                    throw new IllegalArgumentException("aquisicao deve ser um objeto ou null");
                } else {
                    desconhecidos(a, CAMPOS_AQUISICAO, "aquisicao.");
                    Campo<Integer> meses = inteiro(a, "garantiaMeses", 0, 600);
                    aquisicao = new Campo<>(true, new Aquisicao(data(a, "dataCompra"), texto(a, "fornecedor", 255),
                            texto(a, "notaFiscal", 255), decimal(a, "valor"), data(a, "garantiaInicio"), meses,
                            booleano(a, "garantiaVitalicia")));
                }
            }
            Campo<Integer> colaboradorId = inteiro(corpo, "colaboradorId", 1, Integer.MAX_VALUE);
            return new Pedido(texto(corpo, "patrimonio", 255), inteiro(corpo, "estadoId", 1, Integer.MAX_VALUE),
                    new Campo<>(colaboradorId.presente(), colaboradorId.valor() == null ? null : colaboradorId.valor().longValue()),
                    texto(corpo, "responsavel", 120), data(corpo, "responsavelDesde"),
                    texto(corpo, "responsavelObservacao", 500), documento(corpo), vinculo(corpo), aquisicao);
        }

        /** CPF ou CNPJ, com ou sem pontuação; guardado só com os dígitos. */
        private static Campo<String> documento(JsonNode no) {
            Campo<String> t = texto(no, "responsavelDocumento", 30);
            return t.valor() == null ? t : new Campo<>(true, DocumentoFiscal.normalizar(t.valor()));
        }

        private static Campo<Vinculo> vinculo(JsonNode no) {
            Campo<String> t = texto(no, "responsavelVinculo", 10);
            return t.valor() == null ? new Campo<>(t.presente(), null) : new Campo<>(true, Vinculo.de(t.valor()));
        }

        private static void desconhecidos(JsonNode no, Set<String> conhecidos, String prefixo) {
            for (String nome : no.propertyNames()) {
                if (!conhecidos.contains(nome)) {
                    throw new IllegalArgumentException("Campo desconhecido: " + prefixo + nome);
                }
            }
        }

        private static Campo<String> texto(JsonNode no, String campo, int max) {
            if (!no.has(campo)) return Campo.ausente();
            JsonNode v = no.get(campo);
            if (v.isNull()) return new Campo<>(true, null);
            if (!v.isString()) throw new IllegalArgumentException(campo + " deve ser texto");
            String s = v.stringValue().trim();
            if (s.length() > max) throw new IllegalArgumentException(campo + " aceita até " + max + " caracteres");
            return new Campo<>(true, s.isEmpty() ? null : s);
        }

        private static Campo<Integer> inteiro(JsonNode no, String campo, int min, int max) {
            if (!no.has(campo)) return Campo.ausente();
            JsonNode v = no.get(campo);
            if (v.isNull()) return new Campo<>(true, null);
            if (!v.isIntegralNumber() || v.asLong() < min || v.asLong() > max) {
                throw new IllegalArgumentException(campo + " deve ser um inteiro entre " + min + " e " + max);
            }
            return new Campo<>(true, v.asInt());
        }

        private static Campo<BigDecimal> decimal(JsonNode no, String campo) {
            if (!no.has(campo)) return Campo.ausente();
            JsonNode v = no.get(campo);
            if (v.isNull()) return new Campo<>(true, null);
            BigDecimal d;
            try {
                d = v.isNumber() ? v.decimalValue() : v.isString() ? new BigDecimal(v.stringValue().trim()) : null;
            } catch (NumberFormatException e) {
                d = null;
            }
            if (d == null || d.signum() < 0 || d.scale() > 2 || d.compareTo(new BigDecimal("9999999999")) > 0) {
                throw new IllegalArgumentException(campo + " deve ser um valor em reais, sem negativo, com até 2 casas");
            }
            return new Campo<>(true, d.signum() == 0 ? null : d);
        }

        private static Campo<LocalDate> data(JsonNode no, String campo) {
            if (!no.has(campo)) return Campo.ausente();
            JsonNode v = no.get(campo);
            if (v.isNull()) return new Campo<>(true, null);
            try {
                return new Campo<>(true, LocalDate.parse(v.asString("")));
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException(campo + " deve ser uma data no formato AAAA-MM-DD");
            }
        }

        private static Campo<Boolean> booleano(JsonNode no, String campo) {
            if (!no.has(campo)) return Campo.ausente();
            JsonNode v = no.get(campo);
            if (v.isNull()) return new Campo<>(true, false);
            if (!v.isBoolean()) throw new IllegalArgumentException(campo + " deve ser true ou false");
            return new Campo<>(true, v.booleanValue());
        }
    }
}
