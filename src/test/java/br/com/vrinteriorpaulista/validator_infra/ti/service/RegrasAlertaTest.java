package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Criptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.StatusCriptografia;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RegrasAlertaTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 27, 12, 0);
    private static final LocalDate HOJE = AGORA.toLocalDate();

    private static final RegrasAlerta.Limites PADRAO = new RegrasAlerta.Limites(90, 3, 60, true, List.of());
    private final RegrasAlerta regras = new RegrasAlerta(PADRAO);

    /** Equipamento sem nenhum alerta; cada teste muda só o que interessa. */
    private static RegrasAlerta.Dados ok() {
        return new RegrasAlerta.Dados(AGORA.minusHours(2), List.of(volume("C:", 50, true)), HOJE.plusYears(1),
                "PAT-001", List.of(new Software("Google Chrome", "158.0", "application", "Outros")));
    }

    private List<AlertaTi> avaliar(RegrasAlerta.Dados d) {
        return regras.avaliar(d, AGORA);
    }

    @Test
    void semAlertaStatusOk() {
        List<AlertaTi> alertas = avaliar(ok());

        assertThat(alertas).isEmpty();
        assertThat(RegrasAlerta.status(alertas)).isEqualTo(StatusEquipamento.OK);
    }

    @Nested
    class Disco {

        @Test
        void abaixoDoLimiteNaoAlerta() {
            assertThat(avaliar(comVolumes(volume("C:", 89, true)))).isEmpty();
        }

        @Test
        void noLimiteViraProblema() {
            List<AlertaTi> alertas = avaliar(comVolumes(volume("C:", 90, true), volume("D:", 40, true)));

            assertThat(alertas).containsExactly(
                    new AlertaTi(TipoAlerta.DISCO_CHEIO, StatusEquipamento.PROBLEMA, "Disco cheio: C: 90%"));
            assertThat(RegrasAlerta.status(alertas)).isEqualTo(StatusEquipamento.PROBLEMA);
        }

        @Test
        void variosVolumesCheiosNumAlertaSo() {
            List<AlertaTi> alertas = avaliar(comVolumes(volume("C:", 95, true), volume("D:", 91, true)));

            assertThat(alertas).singleElement().extracting(AlertaTi::mensagem).isEqualTo("Discos cheios: C: 95%, D: 91%");
        }

        @Test
        void volumeNaoMonitoradoNaoAlerta() {
            assertThat(avaliar(comVolumes(volume("Local Disk", 99, false)))).isEmpty();
        }

        @Test
        void semFichaNaoAvaliaDisco() {
            RegrasAlerta.Dados d = ok();
            assertThat(avaliar(new RegrasAlerta.Dados(d.ultimaColeta(), null, d.garantiaAte(), d.patrimonio(), null))).isEmpty();
        }

        @Test
        void limiteConfiguravel() {
            RegrasAlerta rigida = new RegrasAlerta(new RegrasAlerta.Limites(80, 3, 60, true, List.of()));
            assertThat(rigida.avaliar(comVolumes(volume("C:", 85, true)), AGORA)).hasSize(1);
        }
    }

    @Nested
    class SemColeta {

        @Test
        void exatamenteTresDiasAindaNaoAlerta() {
            assertThat(avaliar(comColeta(AGORA.minusDays(3)))).isEmpty();
        }

        @Test
        void maisDeTresDiasViraSemColeta() {
            List<AlertaTi> alertas = avaliar(comColeta(AGORA.minusDays(3).minusMinutes(1)));

            assertThat(alertas).singleElement().satisfies(a -> {
                assertThat(a.tipo()).isEqualTo(TipoAlerta.SEM_COLETA);
                assertThat(a.nivel()).isEqualTo(StatusEquipamento.SEM_COLETA);
                assertThat(a.mensagem()).isEqualTo("Sem coleta há 3 dias (última em 24/11/2026 11:59)");
            });
            assertThat(RegrasAlerta.status(alertas)).isEqualTo(StatusEquipamento.SEM_COLETA);
        }

        @Test
        void nuncaColetado() {
            assertThat(avaliar(comColeta(null))).singleElement()
                    .isEqualTo(new AlertaTi(TipoAlerta.SEM_COLETA, StatusEquipamento.SEM_COLETA, "Nenhuma coleta do agente GLPI"));
        }
    }

    @Nested
    class Garantia {

        @Test
        void vencida() {
            assertThat(avaliar(comGarantia(HOJE.minusDays(1)))).singleElement()
                    .isEqualTo(new AlertaTi(TipoAlerta.GARANTIA, StatusEquipamento.ATENCAO, "Garantia vencida em 26/11/2026"));
        }

        @Test
        void vencendoEmAte60Dias() {
            assertThat(avaliar(comGarantia(HOJE.plusDays(60)))).singleElement()
                    .isEqualTo(new AlertaTi(TipoAlerta.GARANTIA, StatusEquipamento.ATENCAO, "Garantia vence em 60 dias (26/01/2027)"));
            assertThat(avaliar(comGarantia(HOJE))).singleElement().extracting(AlertaTi::mensagem)
                    .isEqualTo("Garantia vence hoje (27/11/2026)");
        }

        @Test
        void maisDe60DiasNaoAlerta() {
            assertThat(avaliar(comGarantia(HOJE.plusDays(61)))).isEmpty();
        }

        @Test
        void semGarantiaCadastradaNaoAlerta() {
            assertThat(avaliar(comGarantia(null))).isEmpty();
        }
    }

    @Nested
    class SemPatrimonio {

        @Test
        void semPatrimonioViraAtencao() {
            assertThat(avaliar(comPatrimonio(null))).singleElement()
                    .isEqualTo(new AlertaTi(TipoAlerta.SEM_PATRIMONIO, StatusEquipamento.ATENCAO, "Sem patrimônio cadastrado"));
            assertThat(avaliar(comPatrimonio("  "))).hasSize(1);
        }

        @Test
        void desligavel() {
            RegrasAlerta semEsse = new RegrasAlerta(new RegrasAlerta.Limites(90, 3, 60, false, List.of()));
            assertThat(semEsse.avaliar(comPatrimonio(null), AGORA)).isEmpty();
            assertThat(semEsse.semPatrimonio("Monitor", null)).isEmpty();
            assertThat(semEsse.semPatrimonioAlemDeComputador()).isFalse();
        }

        @Test
        void porPadraoSoComputadorEMonitor() {
            RegrasAlerta padrao = new RegrasAlerta(new RegrasAlerta.Limites(90, 3, 60, true, List.of()));

            assertThat(padrao.semPatrimonio("Monitor", null)).get()
                    .extracting(AlertaTi::tipo).isEqualTo(TipoAlerta.SEM_PATRIMONIO);
            assertThat(padrao.semPatrimonio("Monitor", "000150")).isEmpty();
            // em periférico e impressora o patrimônio é opcional
            assertThat(padrao.semPatrimonio("Peripheral", null)).isEmpty();
            assertThat(padrao.semPatrimonio("Printer", null)).isEmpty();
            assertThat(padrao.semPatrimonioAlemDeComputador()).isTrue();
        }

        @Test
        void tiposConfiguraveis() {
            RegrasAlerta soPerifericos = new RegrasAlerta(new RegrasAlerta.Limites(90, 3, 60, true, List.of(),
                    java.util.Set.of("Peripheral", " ")));

            assertThat(soPerifericos.semPatrimonio("Peripheral", null)).isPresent();
            assertThat(soPerifericos.semPatrimonio("Monitor", null)).isEmpty();
            // e o computador deixa de ter o alerta
            assertThat(soPerifericos.avaliar(comPatrimonio(null), AGORA)).isEmpty();
        }
    }

    @Nested
    class SoftwareProibido {

        private final RegrasAlerta comLista =
                new RegrasAlerta(new RegrasAlerta.Limites(90, 3, 60, true, List.of(" AnyDesk ", "utorrent", "")));

        @Test
        void listaVaziaPorPadraoNaoAlerta() {
            assertThat(avaliar(comSoftwares(new Software("AnyDesk", "8.0.6", "application", "Outros")))).isEmpty();
        }

        @Test
        void instaladoViraAtencaoSemDiferenciarMaiusculas() {
            List<AlertaTi> alertas = comLista.avaliar(comSoftwares(
                    new Software("AnyDesk", "8.0.6", "application", "Outros"),
                    new Software("uTorrent", null, "application", "Outros"),
                    new Software("Google Chrome", "158.0", "application", "Outros")), AGORA);

            assertThat(alertas).singleElement().isEqualTo(new AlertaTi(TipoAlerta.SOFTWARE_PROIBIDO, StatusEquipamento.ATENCAO,
                    "Software proibido instalado: AnyDesk 8.0.6, uTorrent"));
        }

        @Test
        void semProibidoNaoAlerta() {
            assertThat(comLista.avaliar(ok(), AGORA)).isEmpty();
        }
    }

    @Test
    void statusEOPiorAlertaEAListaVemDoMaisGrave() {
        RegrasAlerta.Dados d = new RegrasAlerta.Dados(AGORA.minusDays(10), List.of(volume("C:", 97, true)),
                HOJE.minusDays(5), null, List.of());

        List<AlertaTi> alertas = avaliar(d);

        assertThat(alertas).extracting(AlertaTi::nivel).containsExactly(
                StatusEquipamento.PROBLEMA, StatusEquipamento.SEM_COLETA, StatusEquipamento.ATENCAO, StatusEquipamento.ATENCAO);
        assertThat(RegrasAlerta.status(alertas)).isEqualTo(StatusEquipamento.PROBLEMA);
        assertThat(RegrasAlerta.status(avaliar(comPatrimonio(null)))).isEqualTo(StatusEquipamento.ATENCAO);
        assertThat(RegrasAlerta.status(List.of(
                new AlertaTi(TipoAlerta.SEM_PATRIMONIO, StatusEquipamento.ATENCAO, "x"),
                new AlertaTi(TipoAlerta.SEM_COLETA, StatusEquipamento.SEM_COLETA, "y")))).isEqualTo(StatusEquipamento.SEM_COLETA);
    }

    // ---- Apoio ----

    private static Volume volume(String ponto, int uso, boolean monitorado) {
        return new Volume(ponto, ponto, "NTFS", 1000L, 1000L - uso * 10L, uso, monitorado, false,
                new Criptografia(StatusCriptografia.NAO_CRIPTOGRAFADO, null, null));
    }

    private static RegrasAlerta.Dados comVolumes(Volume... volumes) {
        RegrasAlerta.Dados d = ok();
        return new RegrasAlerta.Dados(d.ultimaColeta(), List.of(volumes), d.garantiaAte(), d.patrimonio(), d.softwares());
    }

    private static RegrasAlerta.Dados comColeta(LocalDateTime coleta) {
        RegrasAlerta.Dados d = ok();
        return new RegrasAlerta.Dados(coleta, d.volumes(), d.garantiaAte(), d.patrimonio(), d.softwares());
    }

    private static RegrasAlerta.Dados comGarantia(LocalDate ate) {
        RegrasAlerta.Dados d = ok();
        return new RegrasAlerta.Dados(d.ultimaColeta(), d.volumes(), ate, d.patrimonio(), d.softwares());
    }

    private static RegrasAlerta.Dados comPatrimonio(String patrimonio) {
        RegrasAlerta.Dados d = ok();
        return new RegrasAlerta.Dados(d.ultimaColeta(), d.volumes(), d.garantiaAte(), patrimonio, d.softwares());
    }

    private static RegrasAlerta.Dados comSoftwares(Software... softwares) {
        RegrasAlerta.Dados d = ok();
        return new RegrasAlerta.Dados(d.ultimaColeta(), d.volumes(), d.garantiaAte(), d.patrimonio(), List.of(softwares));
    }
}
