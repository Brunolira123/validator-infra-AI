package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.entity.Usuario;
import br.com.vrinteriorpaulista.validator_infra.service.UsuarioLogadoService;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Termo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.TermoArquivo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.relatorio.EtiquetasPdf;
import br.com.vrinteriorpaulista.validator_infra.ti.relatorio.TermoPdf;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoArquivoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.TermoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.ItemGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.service.VinculosTi.Dono;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Bem;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Parque;
import org.springframework.beans.factory.annotation.Value;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Etiquetas com QR e termo de responsabilidade dos bens da TI, a partir do parque lido do GLPI (ParqueService).
 */
@Service
public class DocumentosTiService {

    /** Uma folha de etiquetas por bem já passa do razoável; o limite evita um PDF gigante por engano. */
    static final int MAXIMO_ETIQUETAS = 21 * 30;

    private final ParqueService parque;
    private final EtiquetasPdf etiquetas;
    private final TermoPdf termo;
    private final AlteracaoRepository alteracoes;
    private final TermoRepository termos;
    private final TermoArquivoRepository arquivos;
    private final TransactionTemplate transacao;
    private final UsuarioLogadoService usuarioLogado;
    private final String portalUrl;
    private final Clock clock;

    public DocumentosTiService(ParqueService parque, EtiquetasPdf etiquetas, TermoPdf termo, AlteracaoRepository alteracoes,
                               TermoRepository termos, TermoArquivoRepository arquivos,
                               PlatformTransactionManager transacoes, UsuarioLogadoService usuarioLogado,
                               @Value("${app.portal-url:http://localhost}") String portalUrl,
                               @Value("${app.ti.fuso:America/Sao_Paulo}") String fuso) {
        this.parque = parque;
        this.etiquetas = etiquetas;
        this.termo = termo;
        this.alteracoes = alteracoes;
        this.termos = termos;
        this.arquivos = arquivos;
        this.transacao = transacoes == null ? null : new TransactionTemplate(transacoes);
        this.usuarioLogado = usuarioLogado;
        // PORTAL_URL vazio no compose chega aqui como "": o QR precisa de um endereço absoluto
        this.portalUrl = portalUrl.isBlank() ? "http://localhost" : portalUrl.trim().replaceAll("/+$", "");
        this.clock = Clock.system(ZoneId.of(fuso));
    }

    // ---- Etiquetas ----

    /**
     * @param itens lista "tipo:id" (computador:1,periferico:5); ou todos=true com os filtros da tela Patrimônio
     */
    public byte[] etiquetas(String itens, boolean todos, String departamento, String tipo) {
        List<Bem> bens;
        if (todos) {
            bens = parque.bensDoPatrimonio(parque.carregar(), new ParqueService.Filtro(tipo, departamento, null, null));
        } else {
            if (itens == null || itens.isBlank()) {
                throw new IllegalArgumentException("Informe itens (ex.: computador:1,periferico:5) ou todos=true");
            }
            Parque p = parque.carregar();
            bens = pedidos(itens).stream().map(i -> p.bem(i.tipo(), i.id())).toList();
        }
        if (bens.isEmpty()) {
            throw new IllegalArgumentException("Nenhum bem para imprimir com esses filtros");
        }
        if (bens.size() > MAXIMO_ETIQUETAS) {
            throw new IllegalArgumentException("No máximo " + MAXIMO_ETIQUETAS + " etiquetas por PDF; use os filtros");
        }
        return etiquetas.gerar(bens.stream().map(this::etiqueta).toList());
    }

    EtiquetasPdf.Etiqueta etiqueta(Bem b) {
        ItemGlpi i = b.item();
        return new EtiquetasPdf.Etiqueta(url(i.tipoItem(), i.id()), i.patrimonio(), i.nome(), i.tipo(), i.serie());
    }

    /** Para onde o QR aponta: a página do item no portal. */
    String url(TipoItem tipo, int id) {
        return portalUrl + "/ti/item/" + tipo.slug() + "/" + id;
    }

    record Pedido(TipoItem tipo, int id) {}

    static List<Pedido> pedidos(String itens) {
        Set<Pedido> pedidos = new LinkedHashSet<>();
        for (String parte : itens.split(",")) {
            String p = parte.trim();
            if (p.isEmpty()) continue;
            String[] tipoEId = p.split(":");
            if (tipoEId.length != 2 || !tipoEId[1].trim().matches("\\d{1,9}")) {
                throw new IllegalArgumentException("Item inválido: \"" + p + "\". Use tipo:id, ex.: computador:1");
            }
            pedidos.add(new Pedido(TipoItem.doSlug(tipoEId[0].trim()), Integer.parseInt(tipoEId[1].trim())));
        }
        if (pedidos.isEmpty()) {
            throw new IllegalArgumentException("Informe itens (ex.: computador:1,periferico:5) ou todos=true");
        }
        return List.copyOf(pedidos);
    }

    // ---- Termo ----

    /** O PDF gerado e o nome com que ele foi entregue (e guardado). */
    public record ArquivoPdf(String nome, byte[] pdf) {}

    public static String nomeDoTermo(TipoItem tipo, int id) {
        return "termo-" + tipo.slug() + "-" + id + ".pdf";
    }

    public static String nomeDoTermoDoColaborador(long id) {
        return "termo-colaborador-" + id + ".pdf";
    }

    /** O PDF exatamente como foi entregue na geração; 404 se o termo não existe ou é de antes da 1.14.1. */
    public ArquivoPdf arquivo(long termoId) {
        TermoArquivo a = arquivos.findById(termoId)
                .orElseThrow(() -> new EntityNotFoundException(termos.existsById(termoId)
                        ? "O PDF deste termo não foi guardado (gerado antes da 1.14.1)" : "Termo não encontrado"));
        return new ArquivoPdf(a.getNome(), a.getPdf());
    }

    static String sha256(byte[] dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Termo de um bem (num computador, com os periféricos ligados a ele), com os dados do colaborador responsável. */
    public byte[] termo(TipoItem tipo, int id) {
        Parque p = parque.carregar();
        Bem bem = p.bem(tipo, id);
        if (bem.responsavel() == null) {
            throw new IllegalArgumentException("Defina o responsável antes de gerar o termo");
        }
        List<Bem> bens = new ArrayList<>();
        bens.add(bem);
        if (tipo == TipoItem.COMPUTADOR) {
            bens.addAll(parque.ligadosAo(p, id));
        }
        Dono dono = bem.responsavel();
        byte[] pdf = gerar(dono.nome(), dono.documento(), dono.vinculo(),
                bem.departamento() != null ? bem.departamento().nome() : null, bem.item().nome(), bens,
                Termo.Escopo.ITEM, dono.colaboradorId(), tipo.itemtype(), id, nomeDoTermo(tipo, id));
        alteracoes.save(new Alteracao(tipo.itemtype(), id, "termo", null, "termo gerado por " + quem(), usuarioLogado.usuario().getLogin(),
                clock.instant()));
        return pdf;
    }

    /** Termo do colaborador com todos os bens dele (os próprios e os periféricos herdados dos computadores dele). */
    public byte[] termoDoColaborador(Colaborador c, String departamento, List<Bem> bens) {
        if (bens.isEmpty()) {
            throw new IllegalArgumentException("O colaborador não tem itens sob responsabilidade");
        }
        byte[] pdf = gerar(c.getNome(), c.getDocumento(), c.getVinculo(), departamento,
                bens.size() + (bens.size() == 1 ? " item" : " itens"), bens, Termo.Escopo.COLABORADOR, c.getId(), null, null,
                nomeDoTermoDoColaborador(c.getId()));
        alteracoes.save(new Alteracao(PatrimonioService.ITEMTYPE_COLABORADOR, Math.toIntExact(c.getId()), "termo", null,
                "termo gerado por " + quem() + " (" + bens.size() + (bens.size() == 1 ? " item)" : " itens)"),
                usuarioLogado.usuario().getLogin(), clock.instant()));
        return pdf;
    }

    private byte[] gerar(String nome, String documento, Vinculo vinculo, String departamento, String equipamento,
                         List<Bem> bens, Termo.Escopo escopo, Long colaboradorId, String itemtype, Integer glpiId,
                         String nomeArquivo) {
        if (vinculo == null) {
            throw new IllegalArgumentException("Defina o vínculo do responsável (CLT, PJ…) antes de gerar o termo");
        }
        List<TermoPdf.Linha> linhas = bens.stream().map(DocumentosTiService::linha).toList();
        List<BigDecimal> valores = bens.stream().map(b -> b.aquisicao() != null ? b.aquisicao().valor() : null)
                .filter(Objects::nonNull).toList();
        String total = valores.isEmpty() ? null : reais(valores.stream().reduce(BigDecimal.ZERO, BigDecimal::add));

        // o documento completo só aparece aqui, no PDF do termo
        byte[] pdf = termo.gerar(new TermoPdf.Dados(nome, documento, vinculo, departamento, equipamento,
                LocalDate.now(clock), linhas, total));

        Usuario u = usuarioLogado.usuario();
        Termo t = new Termo();
        t.setColaboradorId(colaboradorId);
        t.setColaboradorNome(nome == null ? "?" : nome);
        t.setEscopo(escopo);
        t.setItemtype(itemtype);
        t.setGlpiId(glpiId);
        t.setGeradoEm(clock.instant());
        t.setGeradoPor(u.getLogin());
        t.setGeradoPorNome(u.getNome());
        for (Bem b : bens) {
            ItemGlpi i = b.item();
            t.getItens().add(new Termo.Item(i.tipoItem().itemtype(), i.id(), i.nome(), i.tipo(), i.patrimonio(),
                    b.aquisicao() != null ? b.aquisicao().valor() : null));
        }
        // o termo e o PDF guardado entram juntos: GET /api/ti/termos/{id}.pdf devolve estes mesmos bytes
        transacao.executeWithoutResult(s -> {
            Termo salvo = termos.save(t);
            arquivos.save(new TermoArquivo(salvo.getId(), pdf, sha256(pdf), pdf.length, nomeArquivo));
        });
        return pdf;
    }

    private String quem() {
        Usuario u = usuarioLogado.usuario();
        return u.getNome() != null && !u.getNome().isBlank() ? u.getNome() : u.getLogin();
    }

    static TermoPdf.Linha linha(Bem b) {
        ItemGlpi i = b.item();
        return new TermoPdf.Linha(i.tipo(), descricao(i), i.serie(), i.patrimonio(),
                b.aquisicao() != null && b.aquisicao().valor() != null ? reais(b.aquisicao().valor()) : null);
    }

    /** Nome do item e, se não estiverem nele, fabricante e modelo. */
    static String descricao(ItemGlpi i) {
        String nome = i.nome() == null ? "" : i.nome();
        List<String> extra = new ArrayList<>();
        for (String s : new String[]{i.fabricante(), i.modelo()}) {
            if (s != null && !s.isBlank() && !nome.toLowerCase(Locale.ROOT).contains(s.toLowerCase(Locale.ROOT))) {
                extra.add(s.trim());
            }
        }
        return extra.isEmpty() ? nome : nome + " (" + String.join(" ", extra) + ")";
    }

    static String reais(BigDecimal v) {
        return "R$ " + new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(new Locale("pt", "BR"))).format(v);
    }
}
