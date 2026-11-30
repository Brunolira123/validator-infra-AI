package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DiscordNotifier;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviado;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviadoId;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlertaEnviadoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.AlertasDiscordTi.Resultado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Alertas da TI no Discord: estado em ti.alerta_enviado (banco real), TiService e Discord mockados. */
@IntegrationTest
class AlertasDiscordTiIntegrationTest {

    private static final List<String> TIPOS = List.of("DISCO_CHEIO", "SEM_COLETA", "GARANTIA", "SOFTWARE_PROIBIDO",
            "MONITOR_SEM_SERIE");
    private static final Clock RELOGIO = Clock.fixed(Instant.parse("2026-12-05T13:00:00Z"), ZoneOffset.UTC);

    private static final Alerta DISCO = new Alerta(TipoAlerta.DISCO_CHEIO, StatusEquipamento.PROBLEMA, 1, "Computer",
            "NOTE FINANCEIRO 01", "Disco cheio: C: 93%");
    private static final Alerta MONITOR = new Alerta(TipoAlerta.MONITOR_SEM_SERIE, StatusEquipamento.ATENCAO, 9, "Monitor",
            "SKG MK241Y", "Monitor sem número de série: confira a etiqueta");
    private static final Alerta SEM_PATRIMONIO = new Alerta(TipoAlerta.SEM_PATRIMONIO, StatusEquipamento.ATENCAO, 1,
            "Computer", "NOTE FINANCEIRO 01", "Sem patrimônio cadastrado");

    @Autowired
    private AlertaEnviadoRepository enviados;

    private final TiService ti = mock(TiService.class);
    private final GlpiClient glpi = mock(GlpiClient.class);
    private final DiscordNotifier discord = mock(DiscordNotifier.class);
    private AlertasDiscordTi alertas;

    @BeforeEach
    void setUp() {
        enviados.deleteAll();
        when(glpi.configurado()).thenReturn(true);
        alertas = novo(true, TIPOS);
    }

    @Test
    void primeiraExecucaoSoRegistraSemEnviar() {
        agora(DISCO, MONITOR, SEM_PATRIMONIO);

        assertThat(alertas.verificar()).isEqualTo(Resultado.PRIMEIRA_EXECUCAO);

        verifyNoInteractions(discord);
        // sem patrimônio não está em app.ti.discord.tipos: nem fica guardado
        assertThat(enviados.findAll()).extracting(AlertaEnviado::chave).containsExactlyInAnyOrder(
                new AlertaEnviadoId("Computer", 1, TipoAlerta.DISCO_CHEIO),
                new AlertaEnviadoId("Monitor", 9, TipoAlerta.MONITOR_SEM_SERIE));
        // e a rodada seguinte, com os mesmos alertas, não envia o que já estava aberto
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_NOVIDADE);
        verifyNoInteractions(discord);
        // nem depois de reiniciar o backend (tabela com linhas = não é mais a primeira)
        assertThat(novo(true, TIPOS).verificar()).isEqualTo(Resultado.SEM_NOVIDADE);
        verifyNoInteractions(discord);
    }

    @Test
    void alertaNovoEnviaUmaVez() {
        agora(DISCO);
        alertas.verificar();

        agora(DISCO, MONITOR);
        assertThat(alertas.verificar()).isEqualTo(Resultado.ENVIADO);
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_NOVIDADE);
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_NOVIDADE);

        verify(discord, times(1)).tiInterna("🖥️ TI Interna · SKG MK241Y: Monitor sem número de série: confira a etiqueta");
        verify(discord, times(1)).tiInterna(anyString());
        AlertaEnviado salvo = enviados.findById(new AlertaEnviadoId("Monitor", 9, TipoAlerta.MONITOR_SEM_SERIE)).orElseThrow();
        assertThat(salvo.getDesde()).isEqualTo(RELOGIO.instant());
        assertThat(salvo.getResolvidoEm()).isNull();
    }

    @Test
    void alertaResolvidoEnviaResolvidoEVoltandoAvisaDeNovo() {
        agora(DISCO, MONITOR);
        alertas.verificar();

        agora(MONITOR);
        assertThat(alertas.verificar()).isEqualTo(Resultado.ENVIADO);
        verify(discord).tiInterna("✅ TI Interna · NOTE FINANCEIRO 01: disco cheio resolvido");
        assertThat(enviados.findById(new AlertaEnviadoId("Computer", 1, TipoAlerta.DISCO_CHEIO)).orElseThrow()
                .getResolvidoEm()).isEqualTo(RELOGIO.instant());
        // resolvido não se repete
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_NOVIDADE);

        // o disco encheu de novo: novo aviso
        agora(DISCO, MONITOR);
        assertThat(alertas.verificar()).isEqualTo(Resultado.ENVIADO);
        verify(discord).tiInterna("🖥️ TI Interna · NOTE FINANCEIRO 01: Disco cheio: C: 93%");
        assertThat(enviados.findById(new AlertaEnviadoId("Computer", 1, TipoAlerta.DISCO_CHEIO)).orElseThrow()
                .getResolvidoEm()).isNull();
    }

    @Test
    void variosNaMesmaRodadaVaoNumaMensagem() {
        agora();
        alertas.verificar(); // primeira, vazia: na rodada seguinte o que aparecer já é novidade

        agora(DISCO, MONITOR);
        assertThat(alertas.verificar()).isEqualTo(Resultado.ENVIADO);

        verify(discord).tiInterna("🖥️ TI Interna · NOTE FINANCEIRO 01: Disco cheio: C: 93%\n"
                + "🖥️ TI Interna · SKG MK241Y: Monitor sem número de série: confira a etiqueta");
    }

    @Test
    void semGlpiNaoFazNada() {
        agora(DISCO);
        alertas.verificar();

        // GLPI fora do ar, lista do cache velho: não pode virar "resolvido"
        when(ti.alertas()).thenReturn(new AlertasResponse(false, RELOGIO.instant(), List.of()));
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_GLPI);
        when(ti.alertas()).thenThrow(new ServicoIndisponivelException("GLPI indisponível", null));
        assertThat(alertas.verificar()).isEqualTo(Resultado.SEM_GLPI);

        verifyNoInteractions(discord);
        assertThat(enviados.findAll()).singleElement().extracting(AlertaEnviado::aberto).isEqualTo(true);
    }

    @Test
    void desligado() {
        agora(DISCO);
        assertThat(novo(false, TIPOS).verificar()).isEqualTo(Resultado.DESLIGADO);
        when(glpi.configurado()).thenReturn(false);
        assertThat(alertas.verificar()).isEqualTo(Resultado.DESLIGADO);

        verify(ti, never()).alertas();
        assertThat(enviados.count()).isZero();
    }

    @Test
    void agendadoSoRodaComWebhook() {
        agora(DISCO);
        when(discord.ligado()).thenReturn(false);
        alertas.agendado();
        verify(ti, never()).alertas();

        when(discord.ligado()).thenReturn(true);
        alertas.agendado();
        verify(ti).alertas();
    }

    // ---- Apoio ----

    private record Alerta(TipoAlerta tipo, StatusEquipamento nivel, int id, String itemtype, String nome, String mensagem) {}

    private AlertasDiscordTi novo(boolean ativo, List<String> tipos) {
        return new AlertasDiscordTi(ti, glpi, enviados, discord, ativo, tipos, RELOGIO);
    }

    private void agora(Alerta... alertas) {
        Map<TipoAlerta, List<Alerta>> porTipo = Arrays.stream(alertas).collect(Collectors.groupingBy(Alerta::tipo));
        List<AlertasResponse.Grupo> grupos = porTipo.entrySet().stream()
                .map(g -> new AlertasResponse.Grupo(g.getKey(), g.getValue().get(0).nivel(), g.getValue().size(),
                        g.getValue().stream().map(a -> new AlertasResponse.Ocorrencia(a.id(), a.nome(), null, a.nivel(),
                                a.mensagem(), a.itemtype())).toList()))
                .sorted(java.util.Comparator.comparing(AlertasResponse.Grupo::tipo))
                .toList();
        when(ti.alertas()).thenReturn(new AlertasResponse(true, RELOGIO.instant(), grupos));
    }
}
