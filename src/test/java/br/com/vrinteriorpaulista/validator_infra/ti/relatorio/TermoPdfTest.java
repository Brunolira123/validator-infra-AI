package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintImage;
import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JasperPrint;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class TermoPdfTest {

    /** Área útil sobre o timbrado, como no cronograma. */
    private static final int TOPO = 95;
    private static final int BASE = 842 - 90;
    private static final int ESQUERDA = 40;
    private static final int DIREITA = 595 - 40;

    private final TermoPdf termo = new TermoPdf(new ClassPathResource("relatorios/termo-texto.txt"), "Limeira",
            "VR Interior Paulista");

    @Test
    void localEDataPorExtenso() {
        assertThat(termo.localEData(LocalDate.of(2026, 12, 5))).isEqualTo("Limeira, 05 de dezembro de 2026");
        assertThat(termo.localEData(LocalDate.of(2026, 3, 18))).isEqualTo("Limeira, 18 de março de 2026");
    }

    @Test
    void textoPadraoDoArquivoComAsTrocas() {
        TermoPdf outro = new TermoPdf(new ByteArrayResource(
                "Eu, {responsavel}, recebi da {empresa} os bens acima.\n".getBytes(StandardCharsets.UTF_8)), "Limeira",
                "VR Interior Paulista");

        assertThat(outro.texto("Ana Paula")).isEqualTo("Eu, Ana Paula, recebi da VR Interior Paulista os bens acima.");
        assertThat(termo.texto("Ana Paula")).startsWith("Declaro que recebi da VR Interior Paulista")
                .contains("art. 462, § 1º, da CLT");
    }

    @Test
    void termoComOsBensEAsAssinaturas() throws IOException {
        byte[] pdf = termo.gerar(new TermoPdf.Dados("Carlos Mendes", "NOTE FINANCEIRO 01", LocalDate.of(2026, 12, 5),
                List.of(new TermoPdf.Linha("Notebook", "NOTE FINANCEIRO 01 (Dell Latitude 5420)", "SERIE-PC-001", null,
                                "R$ 5.890,00"),
                        new TermoPdf.Linha("Monitor", "DELL P2419H", "MON-TESTE-001", "000151", null)),
                "R$ 5.890,00"));

        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        assertThat(texto(pdf)).contains("Termo de Responsabilidade de Equipamento", "VR Interior Paulista", "Responsável",
                "Carlos Mendes", "Equipamento", "05/12/2026", "Tipo", "Descrição", "Série", "Patrimônio", "Valor",
                "NOTE FINANCEIRO 01 (Dell Latitude", "SERIE-PC-001", "R$ 5.890,00", "DELL P2419H", "000151",
                "Valor total: R$ 5.890,00", "Declaro que recebi", "Limeira, 05 de dezembro de 2026",
                "Responsável pelo equipamento", "Pela empresa", "Página 1 de 1");
    }

    @Test
    void semValorNaoMostraTotal() throws IOException {
        byte[] pdf = termo.gerar(new TermoPdf.Dados("Ana Paula", "LG 24MK430H", LocalDate.of(2026, 12, 5),
                List.of(new TermoPdf.Linha("Monitor", "LG 24MK430H", null, "000150", null)), null));

        assertThat(texto(pdf)).contains("LG 24MK430H", "000150").doesNotContain("Valor total");
    }

    @Test
    void muitosBensQuebramPaginaDentroDaAreaUtilComTimbrado() {
        List<TermoPdf.Linha> linhas = IntStream.rangeClosed(1, 45)
                .mapToObj(i -> new TermoPdf.Linha("Periférico", "Item " + i, "SN-" + i, String.format("%06d", i), "R$ 10,00"))
                .toList();

        JasperPrint impresso = termo.preencher(new TermoPdf.Dados("Carlos Mendes", "NOTE FINANCEIRO 01",
                LocalDate.of(2026, 12, 5), linhas, "R$ 450,00"));

        assertThat(impresso.getPages()).hasSizeGreaterThanOrEqualTo(2);
        for (int i = 0; i < impresso.getPages().size(); i++) {
            JRPrintPage pagina = impresso.getPages().get(i);
            int timbrado = 0;
            for (JRPrintElement e : pagina.getElements()) {
                if (e instanceof JRPrintImage) {
                    timbrado++;
                    continue;
                }
                String onde = "página " + (i + 1) + ", x=" + e.getX() + " y=" + e.getY();
                assertThat(e.getY()).as(onde).isGreaterThanOrEqualTo(TOPO);
                assertThat(e.getY() + e.getHeight()).as(onde).isLessThanOrEqualTo(BASE);
                assertThat(e.getX()).as(onde).isGreaterThanOrEqualTo(ESQUERDA);
                assertThat(e.getX() + e.getWidth()).as(onde).isLessThanOrEqualTo(DIREITA);
            }
            assertThat(timbrado).as("timbrado na página " + (i + 1)).isEqualTo(1);
        }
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
