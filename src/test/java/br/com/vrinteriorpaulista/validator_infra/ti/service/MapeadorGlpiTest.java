package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.TipoEvento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Firmware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Monitor;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.PlacaVideo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.TipoDisco;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemIdade;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Mapeamento conferido contra a amostra real do GLPI 11 (anonimizada).
 */
class MapeadorGlpiTest {

    private final MapeadorGlpi mapeador = Fixtures.mapeador();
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
        // G: (Google Drive) também mostra 92%, mas é o cache do C: (nuvem), fora do alerta
        assertThat(alertas.get(0).mensagem()).isEqualTo("Disco cheio: C: 92%");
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

        assertThat(e.usuarioLogado()).isEqualTo("joao.silva");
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
    void volumesSemLetraENuvemNaoEntramNoUsoNemNoAlerta() {
        EquipamentoGlpi e = amostra();

        assertThat(e.discos()).extracting(Volume::nome, Volume::pontoMontagem, Volume::usoPct, Volume::monitorado, Volume::nuvem)
                .containsExactly(
                        tuple("C:", "C:", 92, true, false),
                        tuple("D:", "D:", 52, true, false),
                        tuple("Google Drive", "G:", 92, false, true),
                        tuple("Local Disk", "Local Disk", 92, false, false),
                        tuple("DELLSUPPORT", "DELLSUPPORT", 2, false, false),
                        tuple("Local Disk", "Local Disk", 36, false, false));
    }

    @Test
    void volumeCom0MbNaoVem() {
        FichaGlpi ficha = Fixtures.ficha();
        // como no GLPI de produção: o G: repetido com 0 MB
        ((tools.jackson.databind.node.ArrayNode) ficha.computador().path("_disks")).addObject().putObject("name")
                .put("name", "G:").put("mountpoint", "G:").put("fsname", "FAT32").put("totalsize", 0).put("freesize", 0);

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.discos()).filteredOn(v -> "G:".equals(v.pontoMontagem())).singleElement()
                .satisfies(g -> assertThat(g.totalMb()).isEqualTo(474482L));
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
        assertThat(e.hardware().discosFisicos()).extracting("modelo", "capacidadeMb", "tipo")
                .containsExactly(tuple("KINGSTON SA400S37240G", 240057, TipoDisco.SSD),
                        tuple("KINGSTON SNV2S50", 500107, TipoDisco.SSD));
        // Parsec Virtual Display Adapter fica de fora
        assertThat(e.hardware().placasVideo()).containsExactly(new PlacaVideo("Intel(R) UHD Graphics 620", 1024));
        // Sem a lista de firmwares, só o nome que vem no computador
        assertThat(e.hardware().firmware()).isEqualTo(new Firmware("Dell Inc. BIOS", null, null, null));
        assertThat(e.hardware().monitores()).isEmpty();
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
    void redeSoComIpESemInterfacesVirtuais() {
        EquipamentoGlpi e = amostra();

        // Bluetooth e Ethernet sem IP ficam de fora; OpenVPN/TAP são virtuais; link-local (fe80) fora
        assertThat(e.rede()).containsExactly(new InterfaceRede("Wi-Fi", "Wifi", "02:00:00:00:00:04",
                List.of("10.20.30.45"), List.of("2001:db8::5", "2001:db8::6")));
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

        assertThat(e.softwares()).contains(new Software("Google Chrome", "158.0.8127.37", "application", "Navegadores"));
        // softwarecategories_id 0 = sem categoria
        assertThat(e.softwares()).contains(new Software("Internet Explorer", "11.1882.26100.0", null, "Outros"));
        // KB sem versão
        assertThat(e.softwares()).contains(new Software("KB5054156", null, "update", "Componentes"));
        // Duplicatas exatas (pacotes x86/x64 da Store) aparecem uma vez
        assertThat(e.softwares()).filteredOn(s -> s.nome().equals("Microsoft .Net Native Framework Package 1.7")).hasSize(1);
        // 1.14: os componentes (runtimes, KBs, SDKs) também ficam ocultos por padrão
        assertThat(e.softwares()).filteredOn(mapeador::oculto).hasSize(332)
                .allMatch(s -> s.grupo().equals("Componentes"));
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
    void gruposDeSoftwareComOsPadroesDeProducao() {
        EquipamentoGlpi e = amostra();
        Map<String, String> grupoPorNome = new java.util.HashMap<>();
        e.softwares().forEach(s -> grupoPorNome.putIfAbsent(s.nome(), s.grupo()));

        assertThat(grupoPorNome).containsEntry("LibreOffice 25.2.3.2", "Office")
                .containsEntry("Microsoft Edge", "Navegadores")
                .containsEntry("OpenVPN 2.5.7-I602 amd64", "Segurança")
                .containsEntry("IntelliJ IDEA Community Edition 2025.1.1.1", "Desenvolvimento")
                .containsEntry("Java SE Development Kit 8 Update 111 (64-bit)", "Desenvolvimento")
                .containsEntry("MySQL Server 8.0", "Banco de dados")
                .containsEntry("Microsoft Visual C++ 2013 Redistributable (x64) - 12.0.40664", "Componentes")
                .containsEntry("Java 8 Update 111 (64-bit)", "Componentes")
                .containsEntry("Realtek Audio Driver", "Drivers")
                .containsEntry("Go Programming Language amd64 go1.26.5", "Outros")
                .containsEntry("Microsoft Teams", "Outros");
        // antes da 1.14: Desenvolvimento 119 e Drivers 131 nesta amostra
        Map<String, Long> porGrupo = e.softwares().stream()
                .collect(java.util.stream.Collectors.groupingBy(Software::grupo, java.util.stream.Collectors.counting()));
        assertThat(porGrupo).containsEntry("Desenvolvimento", 13L).containsEntry("Drivers", 7L)
                .containsEntry("Componentes", 332L);
    }

    @Test
    void volumesDaFichaSoOsMonitoradosEOsDaNuvem() {
        EquipamentoGlpi e = amostra();

        assertThat(e.discos()).filteredOn(MapeadorGlpi::volumeDaFicha).extracting(Volume::pontoMontagem)
                .containsExactly("C:", "D:", "G:");
        // recuperação, DELLSUPPORT e partições sem letra (< 2 GB) vão para discosSistema
        assertThat(e.discos()).filteredOn(v -> !MapeadorGlpi.volumeDaFicha(v)).extracting(Volume::nome)
                .containsExactlyInAnyOrder("Local Disk", "DELLSUPPORT", "Local Disk");
    }

    @Test
    void modeloCurtoDoProcessador() {
        assertThat(MapeadorGlpi.modeloCurto("Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz")).isEqualTo("Core i5-8265U");
        assertThat(MapeadorGlpi.modeloCurto("11th Gen Intel(R) Core(TM) i7-1165G7 @ 2.80GHz")).isEqualTo("Core i7-1165G7");
        assertThat(MapeadorGlpi.modeloCurto("Intel(R) Core(TM) Ultra 7 155H")).isEqualTo("Core Ultra 7 155H");
        assertThat(MapeadorGlpi.modeloCurto("AMD Ryzen 5 5500U with Radeon Graphics")).isEqualTo("Ryzen 5 5500U");
        assertThat(MapeadorGlpi.modeloCurto("AMD Ryzen 7 PRO 4750U with Radeon Graphics")).isEqualTo("Ryzen 7 PRO 4750U");
        assertThat(MapeadorGlpi.modeloCurto("AMD Ryzen 5 3400G with Radeon Vega Graphics")).isEqualTo("Ryzen 5 3400G");
        assertThat(MapeadorGlpi.modeloCurto("AMD Ryzen 9 7950X 16-Core Processor")).isEqualTo("Ryzen 9 7950X");
        assertThat(MapeadorGlpi.modeloCurto("Intel(R) Pentium(R) CPU G4560 @ 3.50GHz")).isEqualTo("Pentium G4560");
        assertThat(MapeadorGlpi.modeloCurto(null)).isNull();
        assertThat(MapeadorGlpi.modeloCurto("   ")).isNull();
    }

    @Test
    void firmwareIdadeEMonitorNaFichaCompleta() {
        Map<Integer, JsonNode> firmwares = MapeadorGlpi.firmwaresPorId(Fixtures.firmwares());

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), Fixtures.fichaComHistorico(), firmwares);

        assertThat(e.hardware().firmware()).isEqualTo(new Firmware("Dell Inc. BIOS", "Dell Inc.", "1.10.0", LocalDate.of(2019, 4, 10)));
        // sem data de compra, a idade sai da BIOS
        assertThat(e.idadeOrigem()).isEqualTo(OrigemIdade.BIOS);
        assertThat(e.idadeAnos(LocalDate.of(2026, 11, 30))).isEqualTo(7);
        assertThat(e.maisDe(5, LocalDate.of(2026, 11, 30))).isTrue();
        // fabricante do monitor vem como id (sem expand_dropdowns em _connections): fica null
        assertThat(e.hardware().monitores()).containsExactly(new Monitor("DELL P2419H", null, new BigDecimal("23.8")));
    }

    @Test
    void idadePelaCompraTemPrioridade() {
        FichaGlpi ficha = Fixtures.ficha();
        ((ObjectNode) ficha.computador()).putObject("_infocoms").put("buy_date", "2023-03-15");

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha, MapeadorGlpi.firmwaresPorId(Fixtures.firmwares()));

        assertThat(e.idadeOrigem()).isEqualTo(OrigemIdade.COMPRA);
        assertThat(e.idadeAnos(LocalDate.of(2026, 3, 14))).isEqualTo(2);
        assertThat(e.idadeAnos(LocalDate.of(2026, 3, 15))).isEqualTo(3);
        assertThat(e.maisDe(5, LocalDate.of(2026, 11, 30))).isFalse();
    }

    @Test
    void semCompraNemBiosSemIdade() {
        EquipamentoGlpi e = amostra();

        assertThat(e.idadeOrigem()).isNull();
        assertThat(e.idadeAnos(LocalDate.of(2026, 11, 30))).isNull();
    }

    @Test
    void historicoDoGlpiEmPortugues() {
        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), Fixtures.fichaComHistorico());

        // logs.json: formato real do GLPI 11 (24 linhas, maioria ruído do inventário), valores fictícios
        assertThat(e.eventos()).extracting(EventoHistorico::em, EventoHistorico::tipo, EventoHistorico::descricao)
                .containsExactlyInAnyOrder(
                        tuple(LocalDateTime.of(2026, 1, 10, 10, 0), TipoEvento.PATRIMONIO, "Nome: DESKTOP-TESTE01 → NOTE FINANCEIRO 01"),
                        // removido e adicionado no mesmo minuto, nomes diferentes: troca
                        tuple(LocalDateTime.of(2026, 6, 1, 15, 0, 40), TipoEvento.COMPONENTE,
                                "Disco trocado: TOSHIBA MQ01ABF050 → KINGSTON SNV2S50"),
                        // tamanho achado no pente que está hoje no computador
                        tuple(LocalDateTime.of(2026, 8, 12, 12, 5), TipoEvento.COMPONENTE,
                                "Memória 8 GB adicionada (DDR4 - 2667 - SODIMM)"),
                        tuple(LocalDateTime.of(2026, 9, 1, 12, 0), TipoEvento.USUARIO,
                                "Usuário logado: maria.souza → joao.silva"),
                        tuple(LocalDateTime.of(2026, 9, 2, 9, 30), TipoEvento.PATRIMONIO, "Estado: — → Em uso"),
                        tuple(LocalDateTime.of(2026, 11, 27, 15, 0, 20), TipoEvento.PATRIMONIO, "Dados de compra cadastrados"),
                        tuple(LocalDateTime.of(2026, 11, 27, 15, 0, 30), TipoEvento.PATRIMONIO, "Patrimônio: — → 000143"));
        // ruído fora: software, VM, antivírus, porta de rede, volume, última coleta, placa de rede e as peças
        // redescobertas com o mesmo nome (placa de som e o pente no inventário de 30/11)
        assertThat(e.eventos()).extracting(EventoHistorico::descricao)
                .noneMatch(d -> d.contains("Edge") || d.contains("Realtek") || d.contains("Network") || d.contains("G:"));
        assertThat(e.eventos()).filteredOn(x -> x.descricao().startsWith("Patrimônio")).singleElement()
                .extracting(EventoHistorico::usuario).isEqualTo("portal");
        assertThat(e.eventos()).filteredOn(x -> x.descricao().startsWith("Nome")).singleElement()
                .extracting(EventoHistorico::usuario).isEqualTo("glpi");
    }

    @Test
    void conexoesVaziasComoNoNotebookSemMonitor() {
        FichaGlpi ficha = Fixtures.fichaComHistorico();
        // resposta real de um notebook sem monitor externo: "_connections": []
        ((ObjectNode) ficha.computador()).putArray("_connections");

        EquipamentoGlpi e = mapeador.mapear(Fixtures.computadores().get(0), ficha);

        assertThat(e.hardware().monitores()).isEmpty();
    }

    @Test
    void semDireitoDeLerOHistoricoNaoHaEventos() {
        // a amostra real: _logs = {"error": 401, "message": "..."}
        assertThat(amostra().eventos()).isEmpty();
    }

    @Test
    void tipoDeDiscoPeloModelo() {
        assertThat(MapeadorGlpi.tipoDisco("Samsung SSD 870 EVO 500GB")).isEqualTo(TipoDisco.SSD);
        assertThat(MapeadorGlpi.tipoDisco("WDC WDS480G2G0A-00JH30")).isEqualTo(TipoDisco.SSD);
        assertThat(MapeadorGlpi.tipoDisco("ST1000DM010-2EP102")).isEqualTo(TipoDisco.HDD);
        assertThat(MapeadorGlpi.tipoDisco("WDC WD10EZEX-08WN4A0")).isEqualTo(TipoDisco.HDD);
        assertThat(MapeadorGlpi.tipoDisco("TOSHIBA MQ01ABF050")).isEqualTo(TipoDisco.HDD);
        assertThat(MapeadorGlpi.tipoDisco("Disco genérico")).isNull();
        assertThat(MapeadorGlpi.tipoDisco(null)).isNull();
    }

    @Test
    void usuarioLogado() {
        assertThat(MapeadorGlpi.usuarioLogado("joao@DESKTOP-1")).isEqualTo("joao");
        assertThat(MapeadorGlpi.usuarioLogado("joao")).isEqualTo("joao");
        assertThat(MapeadorGlpi.usuarioLogado("@DESKTOP-1")).isNull();
        assertThat(MapeadorGlpi.usuarioLogado(null)).isNull();
    }
}
