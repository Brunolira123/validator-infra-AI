package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import net.sf.jasperreports.engine.DefaultJasperReportsContext;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintImage;
import net.sf.jasperreports.engine.JRPrintPage;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.renderers.DataRenderable;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Grade Pimaco A4363/6180 (3 x 7 de 63,5 x 38,1 mm) e conteúdo das etiquetas. */
class EtiquetasPdfTest {

    private static final String URL = "https://portal.exemplo.ts.net/ti/item/";

    private final EtiquetasPdf pdf = new EtiquetasPdf(15.1, 7.2, 2.5, 0, "VR Interior Paulista");

    @Test
    void margensPadraoDaPimacoEmPontos() {
        assertThat(pdf.margens()).isEqualTo(new EtiquetasPdf.Margens(43, 20, 7, 0));
        assertThat(EtiquetasPdf.pt(63.5)).isEqualTo(EtiquetasPdf.LARGURA);
        assertThat(EtiquetasPdf.pt(38.1)).isEqualTo(EtiquetasPdf.ALTURA);
    }

    @Test
    void vinteEUmaPorPaginaNaGrade3x7() {
        List<EtiquetasPdf.Etiqueta> etiquetas = IntStream.rangeClosed(1, 22)
                .mapToObj(i -> new EtiquetasPdf.Etiqueta(URL + "periferico/" + i, String.format("%06d", i), "Item " + i,
                        "Mouse", "SN-" + i))
                .toList();

        JasperPrint impresso = pdf.preencher(etiquetas);

        assertThat(impresso.getPages()).hasSize(2);
        List<JRPrintImage> primeira = qrs(impresso.getPages().get(0));
        assertThat(primeira).hasSize(21);
        assertThat(qrs(impresso.getPages().get(1))).hasSize(1);
        // colunas na horizontal: 1, 2, 3 na primeira linha; a 21ª no canto de baixo à direita
        int x0 = 20 + 6;
        int y0 = 43 + 14;
        assertThat(primeira.get(0).getX()).isEqualTo(x0);
        assertThat(primeira.get(0).getY()).isEqualTo(y0);
        assertThat(primeira.get(1).getX()).isEqualTo(x0 + 180 + 7);
        assertThat(primeira.get(2).getX()).isEqualTo(x0 + 2 * (180 + 7));
        assertThat(primeira.get(3).getY()).isEqualTo(y0 + 108);
        assertThat(primeira.get(20).getX()).isEqualTo(x0 + 2 * (180 + 7));
        assertThat(primeira.get(20).getY()).isEqualTo(y0 + 6 * 108);
        // tudo dentro da folha A4
        for (JRPrintElement e : impresso.getPages().get(0).getElements()) {
            assertThat(e.getX() + e.getWidth()).isLessThanOrEqualTo(595);
            assertThat(e.getY() + e.getHeight()).isLessThanOrEqualTo(842);
        }
    }

    @Test
    void conteudoDaEtiquetaESemPatrimonio() {
        JasperPrint impresso = pdf.preencher(List.of(
                new EtiquetasPdf.Etiqueta(URL + "computador/1", "000143", "NOTE FINANCEIRO 01", "Notebook", "SERIE-PC-001"),
                new EtiquetasPdf.Etiqueta(URL + "monitor/3", null, "DELL P2419H", "Monitor", null)));

        List<String> textos = textos(impresso.getPages().get(0));
        assertThat(textos).containsExactly(
                "000143", "NOTE FINANCEIRO 01", "Notebook", "S/N SERIE-PC-001", "VR Interior Paulista",
                "SEM PATRIMÔNIO", "DELL P2419H", "Monitor", "", "VR Interior Paulista");
        assertThat(pdf.gerar(List.of(new EtiquetasPdf.Etiqueta(URL + "monitor/3", " ", "X", "Monitor", null))))
                .startsWith("%PDF-".getBytes());
    }

    @Test
    void qrDaEtiquetaApontaParaOItemNoPortal() throws Exception {
        JasperPrint impresso = pdf.preencher(List.of(
                new EtiquetasPdf.Etiqueta(URL + "periferico/5", "000201", "Mouse óptico M90", "Mouse", null)));

        JRPrintImage qr = qrs(impresso.getPages().get(0)).get(0);
        byte[] png = ((DataRenderable) qr.getRenderer()).getData(DefaultJasperReportsContext.getInstance());
        assertThat(ler(ImageIO.read(new ByteArrayInputStream(png)))).isEqualTo(URL + "periferico/5");
    }

    @Test
    void qrComAcentoECaracteresDeUrl() throws Exception {
        String url = "https://portal.exemplo.ts.net/ti/item/impressora/12?origem=etiqueta&n=ç";
        assertThat(ler(QrCode.imagem(url))).isEqualTo(url);
    }

    @Test
    void margensQueNaoCabemNoA4() {
        assertThatThrownBy(() -> new EtiquetasPdf(15.1, 7.2, 10, 0, "VR"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("não cabem no A4");
        assertThatThrownBy(() -> new EtiquetasPdf(15.1, 7.2, 2.5, 3, "VR"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void espacoEntreLinhasConfiguravel() {
        EtiquetasPdf comEspaco = new EtiquetasPdf(10, 7.2, 2.5, 1, "VR");
        JasperPrint impresso = comEspaco.preencher(IntStream.range(0, 21)
                .mapToObj(i -> new EtiquetasPdf.Etiqueta(URL + "monitor/" + i, null, "M", "Monitor", null)).toList());

        assertThat(impresso.getPages()).hasSize(1);
        List<JRPrintImage> q = qrs(impresso.getPages().get(0));
        assertThat(q.get(3).getY() - q.get(0).getY()).isEqualTo(108 + EtiquetasPdf.pt(1));
    }

    static String ler(BufferedImage img) throws Exception {
        int w = img.getWidth();
        int h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w, h, px)))).getText();
    }

    private static List<JRPrintImage> qrs(JRPrintPage pagina) {
        List<JRPrintImage> qrs = new ArrayList<>();
        for (JRPrintElement e : pagina.getElements()) {
            if (e instanceof JRPrintImage img) qrs.add(img);
        }
        return qrs;
    }

    private static List<String> textos(JRPrintPage pagina) {
        List<String> textos = new ArrayList<>();
        for (JRPrintElement e : pagina.getElements()) {
            if (e instanceof JRPrintText t) textos.add(t.getFullText() == null ? "" : t.getFullText());
        }
        return textos;
    }
}
