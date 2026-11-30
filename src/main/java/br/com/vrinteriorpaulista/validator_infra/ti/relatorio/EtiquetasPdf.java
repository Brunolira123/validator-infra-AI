package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import net.sf.jasperreports.engine.JRBand;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.design.JRDesignBand;
import net.sf.jasperreports.engine.design.JRDesignSection;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Etiquetas de patrimônio com QR (relatorios/etiquetas.jrxml): A4, 3 x 7 etiquetas de 63,5 x 38,1 mm (Pimaco
 * A4363/6180). As margens e os espaços (app.ti.etiquetas.*, em mm) são aplicados no modelo antes de compilar.
 */
@Component
public class EtiquetasPdf {

    static final String MODELO = "relatorios/etiquetas.jrxml";
    static final int COLUNAS = 3;
    static final int LINHAS = 7;
    static final int POR_PAGINA = COLUNAS * LINHAS;
    /** 63,5 x 38,1 mm em pontos. */
    static final int LARGURA = 180;
    static final int ALTURA = 108;
    private static final int PAGINA_LARGURA = 595;
    private static final int PAGINA_ALTURA = 842;

    /** Uma etiqueta. patrimonio null = "SEM PATRIMÔNIO". */
    public record Etiqueta(String url, String patrimonio, String nome, String tipo, String serie) {}

    private final Margens margens;
    private final String empresa;
    private volatile JasperReport compilado;

    record Margens(int topo, int esquerda, int entreColunas, int entreLinhas) {}

    public EtiquetasPdf(@Value("${app.ti.etiquetas.margem-superior-mm:15.1}") double topoMm,
                        @Value("${app.ti.etiquetas.margem-esquerda-mm:7.2}") double esquerdaMm,
                        @Value("${app.ti.etiquetas.espaco-colunas-mm:2.5}") double colunasMm,
                        @Value("${app.ti.etiquetas.espaco-linhas-mm:0}") double linhasMm,
                        @Value("${app.ti.empresa:VR Interior Paulista}") String empresa) {
        this.margens = new Margens(pt(topoMm), pt(esquerdaMm), pt(colunasMm), pt(linhasMm));
        int largura = margens.esquerda() + COLUNAS * LARGURA + (COLUNAS - 1) * margens.entreColunas();
        int altura = margens.topo() + LINHAS * (ALTURA + margens.entreLinhas());
        if (largura > PAGINA_LARGURA || altura > PAGINA_ALTURA || margens.topo() < 0 || margens.esquerda() < 0
                || margens.entreColunas() < 0 || margens.entreLinhas() < 0) {
            throw new IllegalStateException("app.ti.etiquetas.*: as 3 x 7 etiquetas de 63,5 x 38,1 mm não cabem no A4 "
                    + "com essas margens");
        }
        this.empresa = empresa;
    }

    public byte[] gerar(List<Etiqueta> etiquetas) {
        try {
            return JasperExportManager.exportReportToPdf(preencher(etiquetas));
        } catch (JRException e) {
            throw new FalhaNoPdf("Falha ao gerar o PDF das etiquetas", e);
        }
    }

    /** Páginas prontas, antes de exportar (os testes conferem a grade). */
    JasperPrint preencher(List<Etiqueta> etiquetas) {
        List<Map<String, ?>> registros = etiquetas.stream().<Map<String, ?>>map(e -> {
            Map<String, Object> r = new HashMap<>();
            boolean sem = e.patrimonio() == null || e.patrimonio().isBlank();
            r.put("qr", QrCode.imagem(e.url()));
            r.put("patrimonio", sem ? "SEM PATRIMÔNIO" : e.patrimonio().trim());
            r.put("semPatrimonio", sem);
            r.put("nome", texto(e.nome()));
            r.put("tipo", texto(e.tipo()));
            r.put("serie", e.serie() == null || e.serie().isBlank() ? "" : "S/N " + e.serie().trim());
            r.put("empresa", empresa);
            return r;
        }).toList();
        try {
            return JasperFillManager.fillReport(relatorio(), new HashMap<>(), new JRMapCollectionDataSource(registros));
        } catch (JRException e) {
            throw new FalhaNoPdf("Falha ao preencher as etiquetas", e);
        }
    }

    private JasperReport relatorio() {
        JasperReport atual = compilado;
        if (atual == null) {
            synchronized (this) {
                if (compilado == null) {
                    compilado = compilar();
                }
                atual = compilado;
            }
        }
        return atual;
    }

    private JasperReport compilar() {
        try (InputStream modelo = new ClassPathResource(MODELO).getInputStream()) {
            JasperDesign d = JRXmlLoader.load(modelo);
            int linha = ALTURA + margens.entreLinhas();
            d.setTopMargin(margens.topo());
            d.setLeftMargin(margens.esquerda());
            d.setColumnSpacing(margens.entreColunas());
            d.setRightMargin(PAGINA_LARGURA - margens.esquerda() - COLUNAS * LARGURA - (COLUNAS - 1) * margens.entreColunas());
            d.setBottomMargin(Math.max(0, PAGINA_ALTURA - margens.topo() - LINHAS * linha));
            for (JRBand b : ((JRDesignSection) d.getDetailSection()).getBands()) {
                ((JRDesignBand) b).setHeight(linha);
            }
            return JasperCompileManager.compileReport(d);
        } catch (IOException | JRException e) {
            throw new FalhaNoPdf("Falha ao compilar " + MODELO, e);
        }
    }

    Margens margens() {
        return margens;
    }

    static int pt(double mm) {
        return (int) Math.round(mm * 72 / 25.4);
    }

    private static String texto(String s) {
        return s == null ? "" : s.trim();
    }

    /** Erro interno (500), não regra de negócio. */
    static class FalhaNoPdf extends RuntimeException {
        FalhaNoPdf(String mensagem, Throwable causa) {
            super(mensagem, causa);
        }
    }
}
