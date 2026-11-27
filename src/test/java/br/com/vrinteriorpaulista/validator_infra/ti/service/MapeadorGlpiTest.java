package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.InterfaceRede;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.PenteMemoria;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.SistemaOperacional;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.StatusCriptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemUsuario;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Mapeamento conferido contra a amostra real do GLPI 11 (anonimizada).
 */
class MapeadorGlpiTest {

    private final MapeadorGlpi mapeador =
            new MapeadorGlpi(ZoneId.of("UTC"), ZoneId.of("America/Sao_Paulo"), List.of("system"));
    private final RegrasAlerta regras = new RegrasAlerta(new RegrasAlerta.Limites(90, 3, 60, true, List.of()));

    private EquipamentoGlpi amostra() {
        return mapeador.mapear(Fixtures.computadores().get(0), Fixtures.ficha());
    }

    @Test
    void discoCDaAmostraDa92PorCentoEViraProblema() {
        EquipamentoGlpi e = amostra();

        Volume c = e.discos().stream().filter(v -> "C:".equals(v.pontoMontagem())).findFirst().orElseThrow();
        assertThat(c.totalMb()).isEqualTo(474482L);
        assertThat(c.livreMb()).isEqualTo(38772L);
        assertThat(c.usoPct()).isEqualTo(92);
        assertThat(c.monitorado()).isTrue();
        assertThat(e.discoUsoPct()).isEqualTo(92);

        // Coleta da amostra é de 27/11/2026; avaliado no mesmo dia, só disco e patrimônio disparam
        List<AlertaTi> alertas = regras.avaliar(RegrasAlerta.Dados.de(e), LocalDateTime.of(2026, 11, 27, 12, 0));
        assertThat(RegrasAlerta.status(alertas)).isEqualTo(StatusEquipamento.PROBLEMA);
        assertThat(alertas).extracting(AlertaTi::tipo).containsExactly(TipoAlerta.DISCO_CHEIO, TipoAlerta.SEM_PATRIMONIO);
        assertThat(alertas.get(0).nivel()).isEqualTo(StatusEquipamento.PROBLEMA);
        assertThat(alertas.get(0).mensagem()).contains("C: 92%");
    }

    @Test
    void cabecalho() {
        EquipamentoGlpi e = amostra();

        assertThat(e.id()).isEqualTo(1);
        assertThat(e.nome()).isEqualTo("NOTE FINANCEIRO 01");
        assertThat(e.tipo()).isEqualTo("Notebook");
        assertThat(e.fabricante()).isEqualTo("Dell Inc.");
        assertThat(e.modelo()).isEqualTo("Inspiron 3583");
        assertThat(e.serie()).isEqualTo("SERIE-TESTE-001");
        // otherserial null e locations_id 0 na amostra: null, sem erro
        assertThat(e.patrimonio()).isNull();
        assertThat(e.local()).isNull();
        // GLPI grava em UTC: 14:09 UTC = 11:09 em São Paulo
        assertThat(e.ultimaColeta()).isEqualTo(LocalDateTime.of(2026, 11, 27, 11, 9, 23));
        // last_boot vem do agente no horário local, sem conversão
        assertThat(e.ultimoBoot()).isEqualTo(LocalDateTime.of(2026, 11, 27, 8, 31, 22));
        assertThat(e.sistema()).isEqualTo("Microsoft Windows 11 Pro 25H2");
    }

    @Test
    void usuarioSemUsersIdVemDoContactSemOHost() {
        EquipamentoGlpi e = amostra();

        assertThat(e.usuario()).isEqualTo("joao.silva");
        assertThat(e.usuarioOrigem()).isEqualTo(OrigemUsuario.LOGADO);
    }

    @Test
    void usuarioDoGlpiTemPrioridadeSobreOLogado() {
        FichaGlpi ficha = Fixtures.ficha();
        ((ObjectNode) ficha.computador()).put("users_id", "maria.souza");

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.usuario()).isEqualTo("maria.souza");
        assertThat(e.usuarioOrigem()).isEqualTo(OrigemUsuario.GLPI);
    }

    @Test
    void semUsuarioNenhum() {
        FichaGlpi ficha = Fixtures.ficha();
        ((ObjectNode) ficha.computador()).putNull("contact");

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.usuario()).isNull();
        assertThat(e.usuarioOrigem()).isNull();
    }

    @Test
    void volumesSemLetraNaoEntramNoUsoNemNoAlerta() {
        EquipamentoGlpi e = amostra();

        assertThat(e.discos()).extracting(Volume::nome, Volume::pontoMontagem, Volume::usoPct, Volume::monitorado)
                .containsExactly(
                        tuple("C:", "C:", 92, true),
                        tuple("D:", "D:", 52, true),
                        tuple("Google Drive", "G:", 92, true),
                        tuple("Local Disk", "Local Disk", 92, false),
                        tuple("DELLSUPPORT", "DELLSUPPORT", 2, false),
                        tuple("Local Disk", "Local Disk", 36, false));
    }

    @Test
    void criptografia() {
        EquipamentoGlpi e = amostra();

        Volume c = e.discos().get(0);
        assertThat(c.criptografia().status()).isEqualTo(StatusCriptografia.CRIPTOGRAFADO);
        assertThat(c.criptografia().ferramenta()).isEqualTo("BitLocker");
        assertThat(c.criptografia().algoritmo()).isEqualTo("XTS_AES_128");
        // DELLSUPPORT: encryption_status 0 com encryption_tool BitLocker na amostra
        Volume dell = e.discos().get(4);
        assertThat(dell.criptografia().status()).isEqualTo(StatusCriptografia.NAO_CRIPTOGRAFADO);
        assertThat(dell.criptografia().ferramenta()).isNull();
    }

    @Test
    void hardware() {
        EquipamentoGlpi e = amostra();

        assertThat(e.hardware().processador().modelo()).isEqualTo("Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz");
        assertThat(e.hardware().processador().nucleos()).isEqualTo(4);
        assertThat(e.hardware().processador().frequenciaMhz()).isEqualTo(1600);
        assertThat(e.hardware().memoria().totalMb()).isEqualTo(16384);
        assertThat(e.hardware().memoria().pentes()).extracting(PenteMemoria::tipo, PenteMemoria::tamanhoMb)
                .containsExactly(tuple("DDR4 - 2667 - SODIMM", 8192), tuple("DDR4 - 2667 - SODIMM", 8192));
        assertThat(e.hardware().discosFisicos()).extracting("modelo", "capacidadeMb")
                .containsExactly(tuple("KINGSTON SA400S37240G", 240057), tuple("KINGSTON SNV2S50", 500107));
        assertThat(e.hardware().bateria().modelo()).isEqualTo("DELL Y3F7Y6B");
        assertThat(e.hardware().bateria().fabricadaEm()).isEqualTo(LocalDate.of(2019, 5, 16));
        assertThat(e.hardware().bateria().capacidadeRealMwh()).isEqualTo(4172);
    }

    @Test
    void desktopSemBateria() {
        FichaGlpi ficha = Fixtures.ficha();
        ((ObjectNode) ficha.computador().path("_devices")).remove("Item_DeviceBattery");

        assertThat(mapeador.mapear(Fixtures.computadores().get(0), ficha).hardware().bateria()).isNull();
    }

    @Test
    void redeIgnoraInterfacesVirtuais() {
        EquipamentoGlpi e = amostra();

        assertThat(e.rede()).extracting(InterfaceRede::nome, InterfaceRede::tipo, InterfaceRede::mac)
                .containsExactly(
                        tuple("Conexão de Rede Bluetooth", "Ethernet", "02:00:00:00:00:02"),
                        tuple("Ethernet", "Ethernet", "02:00:00:00:00:03"),
                        tuple("Wi-Fi", "Wifi", "02:00:00:00:00:04"));
        // IPv4 primeiro, link-local fora
        assertThat(e.rede().get(2).ips()).containsExactly("10.20.30.45", "2001:db8::5", "2001:db8::6");
        assertThat(e.rede().get(1).ips()).isEmpty();
    }

    @Test
    void semInfocomOsCamposDePatrimonioFicamNull() {
        EquipamentoGlpi e = amostra();

        assertThat(e.aquisicao()).isNotNull();
        assertThat(e.aquisicao().dataCompra()).isNull();
        assertThat(e.aquisicao().fornecedor()).isNull();
        assertThat(e.aquisicao().notaFiscal()).isNull();
        assertThat(e.aquisicao().valor()).isNull();
        assertThat(e.aquisicao().garantiaAte()).isNull();
        assertThat(e.garantiaAte()).isNull();
    }

    @Test
    void comInfocomEGarantia() {
        FichaGlpi ficha = Fixtures.ficha();
        ObjectNode c = (ObjectNode) ficha.computador();
        c.put("locations_id", "Matriz > Financeiro");
        c.put("otherserial", "PAT-00123");
        ObjectNode inf = c.putObject("_infocoms");
        inf.put("buy_date", "2023-02-10");
        inf.put("suppliers_id", "Dell Computadores do Brasil");
        inf.put("bill", "NF 4567");
        inf.put("value", "4599.9000");
        inf.put("warranty_date", "2023-02-15");
        inf.put("warranty_duration", 36);

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.local()).isEqualTo("Matriz > Financeiro");
        assertThat(e.patrimonio()).isEqualTo("PAT-00123");
        assertThat(e.aquisicao().dataCompra()).isEqualTo(LocalDate.of(2023, 2, 10));
        assertThat(e.aquisicao().fornecedor()).isEqualTo("Dell Computadores do Brasil");
        assertThat(e.aquisicao().notaFiscal()).isEqualTo("NF 4567");
        assertThat(e.aquisicao().valor()).isEqualByComparingTo(new BigDecimal("4599.90"));
        assertThat(e.aquisicao().garantiaMeses()).isEqualTo(36);
        assertThat(e.garantiaAte()).isEqualTo(LocalDate.of(2026, 2, 15));
    }

    @Test
    void garantiaVitalicia() {
        FichaGlpi ficha = Fixtures.ficha();
        ObjectNode inf = ((ObjectNode) ficha.computador()).putObject("_infocoms");
        inf.put("warranty_date", "2023-02-15");
        inf.put("warranty_duration", -1);

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.aquisicao().garantiaVitalicia()).isTrue();
        assertThat(e.aquisicao().garantiaMeses()).isNull();
        assertThat(e.garantiaAte()).isNull();
    }

    @Test
    void softwares() {
        EquipamentoGlpi e = amostra();

        assertThat(e.softwares()).contains(new Software("Google Chrome", "158.0.8127.37", "application"));
        // softwarecategories_id 0 = sem categoria
        assertThat(e.softwares()).contains(new Software("Internet Explorer", "11.1882.26100.0", null));
        // KB sem versão
        assertThat(e.softwares()).contains(new Software("KB5054156", null, "update"));
        // Duplicatas exatas (pacotes x86/x64 da Store) aparecem uma vez
        assertThat(e.softwares()).filteredOn(s -> s.nome().equals("Microsoft .Net Native Framework Package 1.7")).hasSize(1);
        assertThat(e.softwares()).filteredOn(mapeador::oculto).hasSize(61)
                .allMatch(s -> s.categoria().equals("system"));
        assertThat(e.softwares()).extracting(Software::nome).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
    }

    @Test
    void sistemaOperacionalEAntivirus() {
        EquipamentoGlpi e = amostra();

        // Formato real: edição vem 0 (vazia) no Windows; o build completo vem no campo de service pack
        assertThat(e.sistemaOperacional()).isEqualTo(new SistemaOperacional("Microsoft Windows 11 Pro", "25H2", null,
                "26200.9974", "64-bit", "10.0.26200", LocalDate.of(2025, 5, 19)));
        assertThat(e.antivirus()).containsExactly(new Antivirus("Windows Defender", "Microsoft Corporation",
                "4.18.26100.4", "1.463.493.0", true, true, null));
    }

    @Test
    void sistemasEmLoteAgrupadosPeloIdDoLink() {
        // items_id vem com o nome do computador; o id sai do link rel=Computer
        Map<Integer, List<JsonNode>> porId = MapeadorGlpi.sistemasPorComputador(Fixtures.sistemasLote());

        assertThat(porId).containsOnlyKeys(1, 2);
        assertThat(porId.get(1)).singleElement().extracting(so -> so.path("items_id").asString()).isEqualTo("NOTE FINANCEIRO 01");
        assertThat(porId.get(2)).hasSize(2); // a linha excluída fica; quem a ignora é o mapeamento
    }

    @Test
    void itemDaListaUsaOSoDoLoteESemAntivirus() {
        Map<Integer, List<JsonNode>> porId = MapeadorGlpi.sistemasPorComputador(Fixtures.sistemasLote());
        JsonNode daLista = Fixtures.computadores().get(0);

        EquipamentoGlpi e = mapeador.mapearNaLista(daLista, Fixtures.json("ficha.json"), porId.get(1));
        assertThat(e.sistema()).isEqualTo("Microsoft Windows 11 Pro 25H2");
        assertThat(e.discoUsoPct()).isEqualTo(92);
        assertThat(e.antivirus()).isEmpty();

        // Sem o inventário, o SO do lote aparece do mesmo jeito
        assertThat(mapeador.mapearNaLista(daLista, null, porId.get(1)).sistema()).isEqualTo("Microsoft Windows 11 Pro 25H2");
        // Linha excluída é ignorada
        assertThat(mapeador.mapearNaLista(daLista, null, porId.get(2)).sistema()).isEqualTo("Microsoft Windows 10 Pro 22H2");
    }

    @Test
    void semSistemaOuAntivirus() {
        FichaGlpi base = Fixtures.ficha();
        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), new FichaGlpi(base.computador(), null, null));

        assertThat(e.sistemaOperacional()).isNull();
        assertThat(e.sistema()).isNull();
        assertThat(e.antivirus()).isEmpty();
    }

    @Test
    void semFichaSoOCabecalhoDaLista() {
        JsonNode daLista = Fixtures.computadores().get(0);

        EquipamentoGlpi e = mapeador.mapear(daLista, null);

        assertThat(e.nome()).isEqualTo("NOTE FINANCEIRO 01");
        assertThat(e.usuario()).isEqualTo("joao.silva");
        assertThat(e.discos()).isEmpty();
        assertThat(e.discoUsoPct()).isNull();
        assertThat(e.softwares()).isNull();
        assertThat(e.hardware()).isNull();
        // Sem ficha, disco e software não são avaliados: só o que vem da lista
        List<AlertaTi> alertas = regras.avaliar(RegrasAlerta.Dados.de(e), LocalDateTime.of(2026, 11, 27, 12, 0));
        assertThat(alertas).extracting(AlertaTi::tipo).containsExactly(TipoAlerta.SEM_PATRIMONIO);
    }

    @Test
    void usuarioLogado() {
        assertThat(MapeadorGlpi.usuarioLogado("joao@DESKTOP-1")).isEqualTo("joao");
        assertThat(MapeadorGlpi.usuarioLogado("joao")).isEqualTo("joao");
        assertThat(MapeadorGlpi.usuarioLogado("@DESKTOP-1")).isNull();
        assertThat(MapeadorGlpi.usuarioLogado(null)).isNull();
    }
}
