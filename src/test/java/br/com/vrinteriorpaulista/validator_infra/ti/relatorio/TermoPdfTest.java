package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintImage;
import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JasperPrint;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class TermoPdfTest {

    /** Área útil sobre o timbrado, como no cronograma. */
    private static final int TOPO = 95;
    private static final int BASE = 842 - 90;
    private static final int ESQUERDA = 40;
    private static final int DIREITA = 595 - 40;

    static final TermoPdf.Empresa EMPRESA = new TermoPdf.Empresa("VR Interior Paulista",
            "VR UNIDADE INTERIOR PAULISTA LTDA - ME", "52.037.724/0001-03",
            "R. Presidente Prudente, 389 - Vila Cidade Jardim, Limeira - SP, 13480-260", "Limeira", "",
            "www.vrsoft.com.br");

    private final TermoPdf termo = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira", EMPRESA);

    private static final String CPF = "12345678909";
    private static final String CNPJ = "12345678000195";

    private static TermoPdf.Dados dados(String responsavel, String documento, Vinculo vinculo, List<TermoPdf.Linha> linhas,
                                        String total) {
        return new TermoPdf.Dados(responsavel, documento, vinculo, "NOTE FINANCEIRO 01", LocalDate.of(2026, 12, 5),
                linhas, total);
    }

    private static TermoPdf.Dados umMonitor(String responsavel, String documento, Vinculo vinculo) {
        return dados(responsavel, documento, vinculo, List.of(new TermoPdf.Linha("Monitor", "LG 24MK430H", null, "000150",
                null)), null);
    }

    @Test
    void localEDataPorExtensoComACidadeDaEmpresa() {
        assertThat(termo.localEData(LocalDate.of(2026, 12, 5))).isEqualTo("Limeira, 05 de dezembro de 2026");
        assertThat(termo.localEData(LocalDate.of(2026, 3, 18))).isEqualTo("Limeira, 18 de março de 2026");

        TermoPdf outraCidade = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
                new TermoPdf.Empresa("VR", null, null, null, "Piracicaba", null, null));
        assertThat(outraCidade.localEData(LocalDate.of(2026, 12, 5))).isEqualTo("Piracicaba, 05 de dezembro de 2026");
        // EMPRESA_CIDADE vazio: vale app.ti.termo.cidade
        TermoPdf semCidade = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
                new TermoPdf.Empresa("VR", null, null, null, "  ", null, null));
        assertThat(semCidade.localEData(LocalDate.of(2026, 12, 5))).isEqualTo("Limeira, 05 de dezembro de 2026");
    }

    @Test
    void cltComCpf() {
        String t = termo.texto(umMonitor("Ana Paula", CPF, Vinculo.CLT));

        assertThat(t).startsWith("Eu, Ana Paula, inscrito(a) no CPF sob o nº 123.456.789-09, declaro que recebi da "
                        + "VR UNIDADE INTERIOR PAULISTA LTDA - ME, inscrita no CNPJ sob o nº 52.037.724/0001-03, com sede em "
                        + "R. Presidente Prudente, 389 - Vila Cidade Jardim, Limeira - SP, 13480-260, em perfeito estado")
                .contains("na condição de colaborador(a) contratado(a) pelo regime CLT.")
                .doesNotContain("{", "}");
    }

    @Test
    void pjComCnpj() {
        String t = termo.texto(umMonitor("Consultoria Silva", CNPJ, Vinculo.PJ));

        assertThat(t).startsWith("Eu, Consultoria Silva, inscrito(a) no CNPJ sob o nº 12.345.678/0001-95, declaro que")
                .contains("na condição de prestador(a) de serviços (pessoa jurídica).");
    }

    @Test
    void semDocumentoAFraseSome() {
        String t = termo.texto(umMonitor("Ana Paula", null, Vinculo.ESTAGIO));

        assertThat(t).startsWith("Eu, Ana Paula, declaro que recebi da VR UNIDADE INTERIOR PAULISTA LTDA - ME,")
                .doesNotContain("inscrito(a)")
                .contains("na condição de estagiário(a).");
        assertThat(termo.texto(umMonitor("Ana Paula", null, Vinculo.OUTRO))).contains("na condição de prestador(a) de serviços.");
    }

    @Test
    void placeholderDesconhecidoFicaComoTexto() {
        TermoPdf outro = new TermoPdf(new ByteArrayResource(
                "Eu, {responsavel}, recebi da {empresa} ({empresa_cnpj}) os bens; {cargo} {vinculo}.\n"
                        .getBytes(StandardCharsets.UTF_8)), "Limeira", EMPRESA);

        assertThat(outro.texto(umMonitor("Ana Paula", null, Vinculo.CLT))).isEqualTo("Eu, Ana Paula, recebi da "
                + "VR UNIDADE INTERIOR PAULISTA LTDA - ME (52.037.724/0001-03) os bens; {cargo} "
                + "colaborador(a) contratado(a) pelo regime CLT.");
    }

    @Test
    void termoComOsBensAEmpresaEAsAssinaturas() throws IOException {
        byte[] pdf = termo.gerar(dados("Carlos Mendes", CPF, Vinculo.CLT,
                List.of(new TermoPdf.Linha("Notebook", "NOTE FINANCEIRO 01 (Dell Latitude 5420)", "SERIE-PC-001", null,
                                "R$ 5.890,00"),
                        new TermoPdf.Linha("Monitor", "DELL P2419H", "MON-TESTE-001", "000151", null)),
                "R$ 5.890,00"));

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(texto(pdf)).contains("Termo de Responsabilidade de Equipamento",
                "Empresa: VR UNIDADE INTERIOR PAULISTA LTDA - ME · CNPJ 52.037.724/0001-03", "Responsável",
                "Carlos Mendes", "Equipamento", "05/12/2026", "Tipo", "Descrição", "Série", "Patrimônio", "Valor",
                "NOTE FINANCEIRO 01 (Dell Latitude", "SERIE-PC-001", "R$ 5.890,00", "DELL P2419H", "000151",
                "Valor total: R$ 5.890,00", "123.456.789-09", "Limeira, 05 de dezembro de 2026",
                "Responsável pelo equipamento", "Pela empresa", "Página 1 de 1",
                "R. Presidente Prudente, 389", "www.vrsoft.com.br");
    }

    @Test
    void rodapeNaPosicaoENaCorDoAntigoComEnderecoAEsquerdaESiteADireita() {
        JasperPrint impresso = termo.preencher(umMonitor("Ana Paula", CPF, Vinculo.CLT));
        Map<String, JRPrintText> rodape = rodape(impresso.getPages().get(0));

        JRPrintText esquerda = rodape.get("rodape-esquerda");
        JRPrintText direita = rodape.get("rodape-direita");
        assertThat(esquerda.getFullText()).isEqualTo("R. Presidente Prudente, 389 - Vila Cidade Jardim, Limeira - SP, 13480-260");
        assertThat(direita.getFullText()).isEqualTo("www.vrsoft.com.br");
        // o rodapé antigo do timbrado: x de ~36 a ~558, base em ~816pt, laranja
        assertThat(esquerda.getX()).isBetween(30, 40);
        assertThat(direita.getX() + direita.getWidth()).isBetween(555, 562);
        assertThat(esquerda.getY()).isBetween(800, 812);
        assertThat(esquerda.getY() + esquerda.getHeight()).isLessThanOrEqualTo(822);
        assertThat(direita.getY()).isEqualTo(esquerda.getY());
        assertThat(esquerda.getForecolor()).isEqualTo(new Color(0xE0, 0x92, 0x2F));
        assertThat(direita.getHorizontalTextAlign().getName()).isEqualTo("Right");
    }

    @Test
    void telefoneEntraADireitaComOSite() {
        TermoPdf comTelefone = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
                new TermoPdf.Empresa("VR", "VR LTDA", null, "Rua A, 1", null, "(19) 3404-0000", "www.vrsoft.com.br"));

        assertThat(comTelefone.rodapeDireita()).isEqualTo("(19) 3404-0000  ·  www.vrsoft.com.br");
    }

    @Test
    void camposVaziosDaEmpresaNaoAparecemENaoQuebramOLayout() throws IOException {
        TermoPdf vazio = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
                new TermoPdf.Empresa("VR Interior Paulista", "", " ", "", "", "", ""));

        assertThat(vazio.blocoEmpresa()).isEqualTo("Empresa: VR Interior Paulista");
        assertThat(vazio.rodapeEsquerda()).isNull();
        assertThat(vazio.rodapeDireita()).isNull();
        JasperPrint impresso = vazio.preencher(umMonitor("Ana Paula", null, Vinculo.CLT));
        assertThat(rodape(impresso.getPages().get(0))).isEmpty();
        assertThat(texto(vazio.gerar(umMonitor("Ana Paula", null, Vinculo.CLT))))
                .contains("Empresa: VR Interior Paulista", "Pela empresa", "LG 24MK430H")
                .doesNotContain("CNPJ 52", "www.vrsoft.com.br", "null");

        // só o site: a direita sem o separador; sem razão social, o CNPJ sozinho
        TermoPdf soSite = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
                new TermoPdf.Empresa(null, null, "52.037.724/0001-03", null, null, null, "www.vrsoft.com.br"));
        assertThat(soSite.rodapeDireita()).isEqualTo("www.vrsoft.com.br");
        assertThat(soSite.blocoEmpresa()).isEqualTo("CNPJ 52.037.724/0001-03");
        Map<String, JRPrintText> r = rodape(soSite.preencher(umMonitor("Ana Paula", null, Vinculo.CLT)).getPages().get(0));
        assertThat(r).containsOnlyKeys("rodape-direita");
    }

    @Test
    void semValorNaoMostraTotal() throws IOException {
        byte[] pdf = termo.gerar(umMonitor("Ana Paula", null, Vinculo.CLT));

        assertThat(texto(pdf)).contains("LG 24MK430H", "000150").doesNotContain("Valor total");
    }

    @Test
    void muitosBensQuebramPaginaDentroDaAreaUtilComTimbradoERodapeEmTodas() {
        List<TermoPdf.Linha> linhas = IntStream.rangeClosed(1, 45)
                .mapToObj(i -> new TermoPdf.Linha("Periférico", "Item " + i, "SN-" + i, String.format("%06d", i), "R$ 10,00"))
                .toList();

        JasperPrint impresso = termo.preencher(dados("Carlos Mendes", CPF, Vinculo.CLT, linhas, "R$ 450,00"));

        assertThat(impresso.getPages()).hasSizeGreaterThanOrEqualTo(2);
        for (int i = 0; i < impresso.getPages().size(); i++) {
            JRPrintPage pagina = impresso.getPages().get(i);
            int timbrado = 0;
            for (JRPrintElement e : pagina.getElements()) {
                if (e instanceof JRPrintImage img) {
                    timbrado++;
                    assertThat(img.getRenderer()).isNotNull();
                    continue;
                }
                if (e.getKey() != null && e.getKey().startsWith("rodape-")) {
                    continue; // fora da área útil de propósito, onde ficava o endereço do timbrado antigo
                }
                String onde = "página " + (i + 1) + ", x=" + e.getX() + " y=" + e.getY();
                assertThat(e.getY()).as(onde).isGreaterThanOrEqualTo(TOPO);
                assertThat(e.getY() + e.getHeight()).as(onde).isLessThanOrEqualTo(BASE);
                assertThat(e.getX()).as(onde).isGreaterThanOrEqualTo(ESQUERDA);
                assertThat(e.getX() + e.getWidth()).as(onde).isLessThanOrEqualTo(DIREITA);
            }
            assertThat(timbrado).as("timbrado na página " + (i + 1)).isEqualTo(1);
            assertThat(rodape(pagina)).as("rodapé na página " + (i + 1)).containsOnlyKeys("rodape-esquerda", "rodape-direita");
        }
    }

    @Test
    void usaOTimbradoSemOEnderecoDaMatriz() {
        assertThat(TermoPdf.TIMBRADO).isEqualTo("relatorios/timbrado-vrip.jpg");
        assertThat(new ClassPathResource(TermoPdf.TIMBRADO).exists()).isTrue();
        // o cronograma continua no timbrado antigo
        assertThat(new ClassPathResource("relatorios/timbrado-confidencial.jpg").exists()).isTrue();
    }

    private static Map<String, JRPrintText> rodape(JRPrintPage pagina) {
        return pagina.getElements().stream()
                .filter(e -> e.getKey() != null && e.getKey().startsWith("rodape-"))
                .map(JRPrintText.class::cast)
                .collect(Collectors.toMap(JRPrintElement::getKey, e -> e));
    }

    static String texto(byte[] pdf) throws IOException {
        PdfReader leitor = new PdfReader(pdf);
        try {
            PdfTextExtractor extrator = new PdfTextExtractor(leitor);
            StringBuilder sb = new StringBuilder();
            for (int pagina = 1; pagina <= leitor.getNumberOfPages(); pagina++) {
                sb.append(extrator.getTextFromPage(pagina)).append('\n');
            }
            return sb.toString();
        } finally {
            leitor.close();
        }
    }
}
