package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.DocumentoFiscal;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Termo de responsabilidade de equipamento (relatorios/termo.jrxml), no timbrado sem endereço
 * (relatorios/timbrado-vrip.jpg) e no esquema do cronograma. Os dados da empresa vêm de app.ti.empresa.* (variáveis
 * EMPRESA_*): o bloco "Empresa: razão social · CNPJ" abaixo do título e o rodapé de texto (endereço à esquerda,
 * telefone e site à direita); campo vazio não aparece.
 * <p>
 * O texto padrão vem de app.ti.termo.texto (relatorios/termo-texto.txt no jar, ou um file: fora dele), lido a cada
 * termo para poder ser trocado sem recompilar. Placeholders: {responsavel}, {documento_frase}, {vinculo}, {empresa}
 * (razão social), {empresa_cnpj} e {empresa_endereco}. Um placeholder desconhecido fica como está, para o erro
 * aparecer no PDF.
 */
@Component
public class TermoPdf {

    static final String MODELO = "relatorios/termo.jrxml";
    static final String TIMBRADO = "relatorios/timbrado-vrip.jpg";
    private static final Locale PT_BR = new Locale("pt", "BR");
    private static final DateTimeFormatter DATA_EXTENSO = DateTimeFormatter.ofPattern("dd 'de' MMMM 'de' yyyy", PT_BR);

    /** Os bens do termo: o item e, num computador, os periféricos ligados a ele. */
    public record Linha(String tipo, String descricao, String serie, String patrimonio, String valor) {}

    /**
     * @param documento CPF ou CNPJ só com dígitos, ou null
     * @param vinculo   obrigatório para gerar (DocumentosTiService confere antes)
     * @param departamento do bem (ou do colaborador, no termo dele); null imprime "Sem departamento"
     * @param equipamento o item, ou "N itens" no termo do colaborador
     */
    public record Dados(String responsavel, String documento, Vinculo vinculo, String departamento, String equipamento,
                        LocalDate data, List<Linha> linhas, String valorTotal) {

        public Dados(String responsavel, String documento, Vinculo vinculo, String equipamento, LocalDate data,
                     List<Linha> linhas, String valorTotal) {
            this(responsavel, documento, vinculo, null, equipamento, data, linhas, valorTotal);
        }
    }

    /**
     * Dados da empresa (app.ti.empresa e app.ti.empresa.*). Vazio vale como ausente.
     *
     * @param nome nome fantasia, usado quando a razão social não está preenchida
     */
    public record Empresa(String nome, String razaoSocial, String cnpj, String endereco, String cidade, String telefone,
                          String site) {

        public Empresa {
            nome = limpo(nome);
            razaoSocial = limpo(razaoSocial);
            cnpj = limpo(cnpj);
            endereco = limpo(endereco);
            cidade = limpo(cidade);
            telefone = limpo(telefone);
            site = limpo(site);
        }

        /** Razão social, ou o nome fantasia se ela não estiver configurada. */
        String razaoOuNome() {
            return razaoSocial != null ? razaoSocial : nome;
        }
    }

    private final Resource texto;
    private final String cidadePadrao;
    private final Empresa empresa;
    private volatile JasperReport compilado;

    @Autowired
    public TermoPdf(@Value("${app.ti.termo.texto:classpath:relatorios/termo-texto.txt}") Resource texto,
                    @Value("${app.ti.termo.cidade:Limeira}") String cidadePadrao,
                    @Value("${app.ti.empresa:VR Interior Paulista}") String nome,
                    @Value("${app.ti.empresa.razao-social:}") String razaoSocial,
                    @Value("${app.ti.empresa.cnpj:}") String cnpj,
                    @Value("${app.ti.empresa.endereco:}") String endereco,
                    @Value("${app.ti.empresa.cidade:}") String cidade,
                    @Value("${app.ti.empresa.telefone:}") String telefone,
                    @Value("${app.ti.empresa.site:}") String site) {
        this(texto, cidadePadrao, new Empresa(nome, razaoSocial, cnpj, endereco, cidade, telefone, site));
    }

    public TermoPdf(Resource texto, String cidadePadrao, Empresa empresa) {
        this.texto = texto;
        this.cidadePadrao = cidadePadrao;
        this.empresa = empresa;
    }

    public byte[] gerar(Dados dados) {
        try {
            return JasperExportManager.exportReportToPdf(preencher(dados));
        } catch (JRException e) {
            throw new EtiquetasPdf.FalhaNoPdf("Falha ao gerar o PDF do termo", e);
        }
    }

    JasperPrint preencher(Dados dados) {
        Map<String, Object> p = new HashMap<>();
        p.put("TIMBRADO", TIMBRADO);
        p.put("RESPONSAVEL", dados.responsavel());
        p.put("DEPARTAMENTO", dados.departamento());
        p.put("EQUIPAMENTO", dados.equipamento());
        p.put("EMITIDO_EM", dados.data().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        p.put("TEXTO", texto(dados));
        p.put("LOCAL_DATA", localEData(dados.data()));
        p.put("EMPRESA", empresa.razaoOuNome());
        p.put("EMPRESA_BLOCO", blocoEmpresa());
        p.put("RODAPE_ESQUERDA", rodapeEsquerda());
        p.put("RODAPE_DIREITA", rodapeDireita());
        p.put("VALOR_TOTAL", dados.valorTotal());
        p.put(JRParameter.REPORT_LOCALE, PT_BR);
        List<Map<String, ?>> registros = dados.linhas().stream().<Map<String, ?>>map(l -> Map.of(
                "tipo", vazio(l.tipo()), "descricao", vazio(l.descricao()), "serie", vazio(l.serie()),
                "patrimonio", vazio(l.patrimonio()), "valor", vazio(l.valor()))).toList();
        try {
            return JasperFillManager.fillReport(relatorio(), p, new JRMapCollectionDataSource(registros));
        } catch (JRException e) {
            throw new EtiquetasPdf.FalhaNoPdf("Falha ao preencher o termo", e);
        }
    }

    /** "Limeira, 05 de dezembro de 2026": a cidade da empresa (EMPRESA_CIDADE) ou app.ti.termo.cidade. */
    String localEData(LocalDate data) {
        String cidade = empresa.cidade() != null ? empresa.cidade() : cidadePadrao;
        return cidade + ", " + data.format(DATA_EXTENSO);
    }

    /** "Empresa: VR UNIDADE INTERIOR PAULISTA LTDA - ME · CNPJ 52.037.724/0001-03", sem as partes vazias. */
    String blocoEmpresa() {
        String nome = empresa.razaoOuNome();
        if (nome == null) {
            return empresa.cnpj() == null ? null : "CNPJ " + empresa.cnpj();
        }
        return "Empresa: " + nome + (empresa.cnpj() == null ? "" : " · CNPJ " + empresa.cnpj());
    }

    /** Endereço, à esquerda do rodapé; null não imprime. */
    String rodapeEsquerda() {
        return empresa.endereco();
    }

    /** Telefone e site, à direita do rodapé; null não imprime. */
    String rodapeDireita() {
        String s = Stream.of(empresa.telefone(), empresa.site()).filter(Objects::nonNull)
                .collect(Collectors.joining("  ·  "));
        return s.isEmpty() ? null : s;
    }

    String texto(Dados dados) {
        Map<String, String> trocas = new LinkedHashMap<>();
        trocas.put("{responsavel}", vazio(dados.responsavel()));
        trocas.put("{documento_frase}", documentoFrase(dados.documento()));
        trocas.put("{vinculo}", dados.vinculo() == null ? "" : dados.vinculo().extenso());
        trocas.put("{empresa_cnpj}", vazio(empresa.cnpj()));
        trocas.put("{empresa_endereco}", vazio(empresa.endereco()));
        trocas.put("{empresa}", vazio(empresa.razaoOuNome()));
        String t;
        try (InputStream in = texto.getInputStream()) {
            t = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new UncheckedIOException("Texto do termo não encontrado em app.ti.termo.texto", e);
        }
        for (Map.Entry<String, String> troca : trocas.entrySet()) {
            t = t.replace(troca.getKey(), troca.getValue());
        }
        return t;
    }

    /**
     * "inscrito(a) no CPF sob o nº 123.456.789-09, " (ou CNPJ), vazio sem documento. O texto padrão traz
     * "Eu, {responsavel}, {documento_frase}declaro": com ou sem documento, a vírgula fica certa.
     */
    static String documentoFrase(String documento) {
        String tipo = DocumentoFiscal.tipo(documento);
        if (tipo == null) {
            return "";
        }
        return "inscrito(a) no " + tipo + " sob o nº " + DocumentoFiscal.formatar(documento) + ", ";
    }

    private JasperReport relatorio() {
        JasperReport atual = compilado;
        if (atual == null) {
            synchronized (this) {
                if (compilado == null) {
                    try (InputStream modelo = new ClassPathResource(MODELO).getInputStream()) {
                        compilado = JasperCompileManager.compileReport(modelo);
                    } catch (IOException | JRException e) {
                        throw new EtiquetasPdf.FalhaNoPdf("Falha ao compilar " + MODELO, e);
                    }
                }
                atual = compilado;
            }
        }
        return atual;
    }

    private static String vazio(String s) {
        return s == null ? "" : s;
    }

    private static String limpo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
