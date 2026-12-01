package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemCadastro;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemTipo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.relatorio.EtiquetasPdf;
import br.com.vrinteriorpaulista.validator_infra.ti.service.DocumentosTiService.Pedido;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.ItemGlpi;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentosTiServiceTest {

    private static final String PORTAL = "https://servidor-inspiron-3647.tail4ddd72.ts.net";

    @Test
    void qrApontaParaOItemNoPortal() {
        DocumentosTiService doc = servico(PORTAL + "/");

        assertThat(doc.url(TipoItem.COMPUTADOR, 1)).isEqualTo(PORTAL + "/ti/item/computador/1");
        assertThat(doc.url(TipoItem.PERIFERICO, 5)).isEqualTo(PORTAL + "/ti/item/periferico/5");
        assertThat(doc.url(TipoItem.IMPRESSORA, 12)).isEqualTo(PORTAL + "/ti/item/impressora/12");
        // PORTAL_URL vazio no compose: ainda um endereço absoluto
        assertThat(servico("").url(TipoItem.MONITOR, 3)).isEqualTo("http://localhost/ti/item/monitor/3");
    }

    @Test
    void etiquetaDoBem() {
        ItemGlpi mouse = new ItemGlpi(TipoItem.PERIFERICO, 5, "Mouse óptico M90", "Mouse", OrigemTipo.GLPI, "Logitech", null,
                "SERIE-PER-005", "000201", "Em uso", OrigemCadastro.MANUAL, null, false, false);

        EtiquetasPdf.Etiqueta e = servico(PORTAL).etiqueta(new ParqueService.Bem(mouse, null, null, false, null, null, false));

        assertThat(e).isEqualTo(new EtiquetasPdf.Etiqueta(PORTAL + "/ti/item/periferico/5", "000201", "Mouse óptico M90",
                "Mouse", "SERIE-PER-005"));
    }

    @Test
    void itensPedidosNaOrdemSemRepetir() {
        assertThat(DocumentosTiService.pedidos(" computador:1, periferico:5,monitor:3,computador:1,"))
                .containsExactly(new Pedido(TipoItem.COMPUTADOR, 1), new Pedido(TipoItem.PERIFERICO, 5),
                        new Pedido(TipoItem.MONITOR, 3));
        for (String errado : new String[]{",", "computador", "computador:", "computador:1:2", "computador:-1", "cadeira:1"}) {
            assertThatThrownBy(() -> DocumentosTiService.pedidos(errado)).as(errado)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void descricaoEValorDoTermo() {
        ItemGlpi pc = new ItemGlpi(TipoItem.COMPUTADOR, 1, "NOTE FINANCEIRO 01", "Notebook", OrigemTipo.GLPI, "Dell Inc.",
                "Latitude 5420", null, null, null, OrigemCadastro.AGENTE, null, false, false);
        ItemGlpi monitor = new ItemGlpi(TipoItem.MONITOR, 3, "DELL P2419H", "Monitor", OrigemTipo.GLPI, "Dell", "P2419H",
                null, null, null, OrigemCadastro.AGENTE, null, false, false);

        assertThat(DocumentosTiService.descricao(pc)).isEqualTo("NOTE FINANCEIRO 01 (Dell Inc. Latitude 5420)");
        // fabricante e modelo já no nome: não repete
        assertThat(DocumentosTiService.descricao(monitor)).isEqualTo("DELL P2419H");
        assertThat(DocumentosTiService.reais(new BigDecimal("5979.9"))).isEqualTo("R$ 5.979,90");
    }

    private static DocumentosTiService servico(String portal) {
        return new DocumentosTiService(null, null, null, null, null, null, null, null, portal, "America/Sao_Paulo");
    }
}
