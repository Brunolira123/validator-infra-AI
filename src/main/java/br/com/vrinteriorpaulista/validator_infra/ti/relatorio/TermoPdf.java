package br.com.vrinteriorpaulista.validator_infra.ti.relatorio;

import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Termo de responsabilidade de equipamento (relatorios/termo.jrxml), no timbrado e no esquema do cronograma. O texto
 * padrão vem de app.ti.termo.texto (relatorios/termo-texto.txt no jar, ou um file: fora dele), lido a cada termo para
 * poder ser trocado sem recompilar; {responsavel} e {empresa} são trocados.
 */
@Component
public class TermoPdf {

    static final String MODELO = "relatorios/termo.jrxml";
    private static final Locale PT_BR = new Locale("pt", "BR");
    private static final DateTimeFormatter DATA_EXTENSO = DateTimeFormatter.ofPattern("dd 'de' MMMM 'de' yyyy", PT_BR);

    /** Os bens do termo: o item e, num computador, os periféricos ligados a ele. */
    public record Linha(String tipo, String descricao, String serie, String patrimonio, String valor) {}

    public record Dados(String responsavel, String equipamento, LocalDate data, List<Linha> linhas, String valorTotal) {}

    private final Resource texto;
    private final String cidade;
    private final String empresa;
    private volatile JasperReport compilado;

    public TermoPdf(@Value("${app.ti.termo.texto:classpath:relatorios/termo-texto.txt}") Resource texto,
                    @Value("${app.ti.termo.cidade:Limeira}") String cidade,
                    @Value("${app.ti.empresa:VR Interior Paulista}") String empresa) {
        this.texto = texto;
        this.cidade = cidade;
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
        p.put("RESPONSAVEL", dados.responsavel());
        p.put("EQUIPAMENTO", dados.equipamento());
        p.put("EMITIDO_EM", dados.data().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        p.put("TEXTO", texto(dados.responsavel()));
        p.put("LOCAL_DATA", localEData(dados.data()));
        p.put("EMPRESA", empresa);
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

    /** "Limeira, 05 de dezembro de 2026". */
    String localEData(LocalDate data) {
        return cidade + ", " + data.format(DATA_EXTENSO);
    }

    String texto(String responsavel) {
        try (InputStream in = texto.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip()
                    .replace("{responsavel}", responsavel)
                    .replace("{empresa}", empresa);
        } catch (IOException e) {
            throw new UncheckedIOException("Texto do termo não encontrado em app.ti.termo.texto", e);
        }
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
}
