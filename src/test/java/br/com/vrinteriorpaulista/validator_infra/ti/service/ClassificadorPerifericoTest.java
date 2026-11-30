package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemCadastro;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.PerifericoDto.OrigemTipo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClientTestes;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.ItemGlpi;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Filtro de ruído, tipo pelo nome e mapeamento dos itens em lote (fixtures da amostra real, com dados fictícios). */
class ClassificadorPerifericoTest {

    private final ClassificadorPeriferico padrao = new ClassificadorPeriferico(ignorarPadrao());

    @Test
    void ruidoDoAgenteComOsPadroesDeProducao() {
        assertThat(padrao.oculto("USB Composite Device", true)).isTrue();
        assertThat(padrao.oculto("USB 2.0 multicard reader", true)).isTrue();
        assertThat(padrao.oculto("Galaxy series, misc. (MTP mode)", true)).isTrue();
        assertThat(padrao.oculto("Generic USB Hub", true)).isTrue();
        assertThat(padrao.oculto("USB Root Hub (USB 3.0)", true)).isTrue();
        assertThat(padrao.oculto("Dispositivo Bluetooth", true)).isTrue();
        assertThat(padrao.oculto("Realtek USB 3.0 Card Reader", true)).isTrue();
        assertThat(padrao.oculto("Jabra Evolve2 40", true)).isFalse();
        assertThat(padrao.oculto("Logitech USB Receiver", true)).isFalse();
    }

    @Test
    void padraoCasaNoComecoDaPalavra() {
        // "MTP" não casa dentro de "SMTP"
        assertThat(padrao.oculto("Servidor SMTP USB", true)).isFalse();
    }

    @Test
    void cadastroManualNuncaFicaOculto() {
        assertThat(padrao.oculto("Hub USB 4 portas", false)).isFalse();
        assertThat(padrao.oculto("USB Hub", false)).isFalse();
    }

    @Test
    void filtroConfiguravel() {
        ClassificadorPeriferico so = new ClassificadorPeriferico(List.of("Receiver", " "));
        assertThat(so.oculto("Logitech USB Receiver", true)).isTrue();
        assertThat(so.oculto("USB Composite Device", true)).isFalse();
        assertThat(new ClassificadorPeriferico(List.of()).oculto("USB Composite Device", true)).isFalse();
    }

    @Test
    void celularPlugadoNoUsb() {
        assertThat(ClassificadorPeriferico.celularUsb("Galaxy series, misc. (MTP mode)", true)).isTrue();
        assertThat(ClassificadorPeriferico.celularUsb("Galaxy series, misc. (MTP mode)", false)).isFalse();
        assertThat(ClassificadorPeriferico.celularUsb("Celular corporativo Galaxy A54", false)).isFalse();
    }

    @Test
    void tipoPeloNome() {
        assertThat(ClassificadorPeriferico.tipoPorNome("Logitech HD Webcam C920")).isEqualTo("Webcam");
        assertThat(ClassificadorPeriferico.tipoPorNome("Integrated Camera")).isEqualTo("Webcam");
        assertThat(ClassificadorPeriferico.tipoPorNome("Jabra Evolve2 40")).isEqualTo("Headset");
        assertThat(ClassificadorPeriferico.tipoPorNome("HyperX Cloud Headset")).isEqualTo("Headset");
        assertThat(ClassificadorPeriferico.tipoPorNome("Fone de ouvido USB")).isEqualTo("Headset");
        assertThat(ClassificadorPeriferico.tipoPorNome("USB Keyboard")).isEqualTo("Teclado");
        assertThat(ClassificadorPeriferico.tipoPorNome("Teclado ABNT2")).isEqualTo("Teclado");
        assertThat(ClassificadorPeriferico.tipoPorNome("HID-compliant mouse")).isEqualTo("Mouse");
        assertThat(ClassificadorPeriferico.tipoPorNome("Dell Dock WD19")).isEqualTo("Dock");
        assertThat(ClassificadorPeriferico.tipoPorNome("Leitor biométrico")).isEqualTo("Leitor");
        assertThat(ClassificadorPeriferico.tipoPorNome("Honeywell Barcode Scanner")).isEqualTo("Leitor");
        assertThat(ClassificadorPeriferico.tipoPorNome("Cadeira giratória")).isEqualTo("Outro");
        assertThat(ClassificadorPeriferico.tipoPorNome(null)).isEqualTo("Outro");
    }

    @Test
    void perifericosDaAmostraReal() {
        List<ItemGlpi> itens = MapeadorItens.itens(TipoItem.PERIFERICO, Fixtures.json("perifericos.json"), padrao);

        assertThat(itens).extracting(ItemGlpi::id, ItemGlpi::nome, ItemGlpi::tipo, ItemGlpi::tipoOrigem, ItemGlpi::origem,
                        ItemGlpi::oculto, ItemGlpi::celularUsb)
                .containsExactly(
                        // os 4 da amostra real: tudo ruído do agente, sem peripheraltypes_id
                        tuple(1, "USB 2.0 multicard reader", "Leitor", OrigemTipo.NOME, OrigemCadastro.AGENTE, true, false),
                        tuple(2, "USB Composite Device", "Outro", OrigemTipo.NOME, OrigemCadastro.AGENTE, true, false),
                        tuple(3, "USB Composite Device", "Outro", OrigemTipo.NOME, OrigemCadastro.AGENTE, true, false),
                        tuple(4, "Galaxy series, misc. (MTP mode)", "Outro", OrigemTipo.NOME, OrigemCadastro.AGENTE, true, true),
                        tuple(5, "Mouse óptico M90", "Mouse", OrigemTipo.GLPI, OrigemCadastro.MANUAL, false, false),
                        tuple(6, "Jabra Evolve2 40", "Headset", OrigemTipo.NOME, OrigemCadastro.AGENTE, false, false),
                        tuple(7, "Nobreak SMS 1200VA", "Nobreak", OrigemTipo.GLPI, OrigemCadastro.MANUAL, false, false));
        assertThat(itens.get(0).fabricante()).isEqualTo("Realtek Semiconductor Corp.");
        assertThat(itens.get(2).fabricante()).isNull(); // manufacturers_id 0
        assertThat(itens.get(4).patrimonio()).isEqualTo("000201");
        assertThat(itens.get(4).estado()).isEqualTo("Em uso");
    }

    @Test
    void monitoresEImpressoras() {
        List<ItemGlpi> monitores = MapeadorItens.itens(TipoItem.MONITOR, Fixtures.json("monitores.json"), padrao);
        List<ItemGlpi> impressoras = MapeadorItens.itens(TipoItem.IMPRESSORA, Fixtures.json("impressoras.json"), padrao);

        assertThat(monitores).extracting(ItemGlpi::nome, ItemGlpi::tipo, ItemGlpi::modelo, ItemGlpi::oculto)
                .containsExactly(tuple("DELL P2419H", "Monitor", "P2419H", false),
                        tuple("LG 24MK430H", "Monitor", "24MK430H", false));
        assertThat(impressoras).singleElement()
                .extracting(ItemGlpi::tipo, ItemGlpi::modelo, ItemGlpi::patrimonio)
                .containsExactly("Impressora", "LaserJet Pro M428fdw", "000099");
    }

    @Test
    void ligacoesEInfocomsEmLote() {
        JsonNode normalizadas = GlpiClientTestes.normalizar(Fixtures.json("ligacoes.json"), "Glpi\\Asset\\Asset_PeripheralAsset");

        Map<String, MapeadorItens.Ligacao> ligacoes = MapeadorItens.ligacoes(normalizadas);
        Map<String, Aquisicao> aquisicoes = MapeadorItens.aquisicoes(Fixtures.json("infocoms.json"), Map.of(3, "Dell Computadores", 4, "Kabum"));

        assertThat(ligacoes).containsEntry("Peripheral#5", new MapeadorItens.Ligacao(6, 1, false))
                .containsEntry("Monitor#3", new MapeadorItens.Ligacao(5, 1, true))
                .doesNotContainKey("Peripheral#7");
        assertThat(aquisicoes.get("Computer#1").fornecedor()).isEqualTo("Dell Computadores");
        assertThat(aquisicoes.get("Computer#1").garantiaAte()).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(aquisicoes.get("Peripheral#5").valor()).isEqualByComparingTo(new BigDecimal("89.90"));
        assertThat(aquisicoes.get("Peripheral#5").fornecedor()).isEqualTo("Kabum");
        assertThat(aquisicoes.get("Monitor#4").fornecedor()).isNull(); // suppliers_id 0
    }

    @Test
    void conexoesDaFichaComOsCamposDaLigacaoVazios() {
        // na amostra real, assoc_id/items_id_* vêm "" com expand_dropdowns: o id é o do próprio periférico
        JsonNode conexoes = Fixtures.json("conexoes.json");
        ItemGlpi p = MapeadorItens.item(TipoItem.PERIFERICO, conexoes.path("Peripheral").get(0), padrao);
        ItemGlpi m = MapeadorItens.item(TipoItem.MONITOR, conexoes.path("Monitor").get(0), padrao);

        assertThat(p.id()).isEqualTo(1);
        assertThat(p.oculto()).isTrue();
        assertThat(m.id()).isEqualTo(3);
        assertThat(m.oculto()).isFalse();
    }

    static List<String> ignorarPadrao() {
        try (var in = Fixtures.class.getResourceAsStream("/application.properties")) {
            Properties p = new Properties();
            p.load(in);
            return List.of(p.getProperty("app.ti.perifericos-ignorar").split(","));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
