package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;
import br.com.vrinteriorpaulista.validator_infra.monitor.service.DiscordNotifier;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertasResponse;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviado;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.AlertaEnviadoId;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlertaEnviadoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Alertas da TI Interna no Discord, no mesmo webhook do monitoramento (DISCORD_WEBHOOK_URL). A cada
 * app.ti.discord.intervalo (30 min) e só com o GLPI disponível, compara os alertas de agora com os já avisados
 * (ti.alerta_enviado): avisa o que apareceu e o que resolveu, uma vez cada, numa só mensagem.
 * <p>
 * Na primeira execução (tabela vazia), só registra o estado atual, sem enviar nada, para não inundar o canal.
 * Com o GLPI fora do ar ou lendo do cache velho (fonteDisponivel=false), não faz nada: sem isso, a falta de dados
 * viraria "resolvido".
 */
@Service
@Slf4j
public class AlertasDiscordTi {

    static final String PREFIXO = "🖥️ TI Interna · ";

    private final TiService ti;
    private final GlpiClient glpi;
    private final AlertaEnviadoRepository enviados;
    private final DiscordNotifier discord;
    private final boolean ativo;
    private final Set<TipoAlerta> tipos;
    private final Clock clock;

    /** Na mesma execução do backend, a tabela vazia depois da 1ª vez não é mais "primeira execução". */
    private volatile boolean jaRodou;

    @org.springframework.beans.factory.annotation.Autowired
    public AlertasDiscordTi(TiService ti, GlpiClient glpi, AlertaEnviadoRepository enviados, DiscordNotifier discord,
                            @Value("${app.ti.discord.ativo:true}") boolean ativo,
                            @Value("${app.ti.discord.tipos:DISCO_CHEIO,SEM_COLETA,GARANTIA,SOFTWARE_PROIBIDO,MONITOR_SEM_SERIE}")
                            List<String> tipos) {
        this(ti, glpi, enviados, discord, ativo, tipos, Clock.systemUTC());
    }

    AlertasDiscordTi(TiService ti, GlpiClient glpi, AlertaEnviadoRepository enviados, DiscordNotifier discord,
                     boolean ativo, List<String> tipos, Clock clock) {
        this.ti = ti;
        this.glpi = glpi;
        this.enviados = enviados;
        this.discord = discord;
        this.ativo = ativo;
        this.tipos = tipos.stream().map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> TipoAlerta.valueOf(s.toUpperCase(Locale.ROOT)))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(TipoAlerta.class)));
        this.clock = clock;
    }

    public enum Resultado {DESLIGADO, SEM_GLPI, PRIMEIRA_EXECUCAO, SEM_NOVIDADE, ENVIADO}

    @Scheduled(fixedDelayString = "${app.ti.discord.intervalo:PT30M}", initialDelayString = "${app.ti.discord.atraso-inicial:PT3M}")
    public void agendado() {
        if (!ativo || !discord.ligado() || !glpi.configurado()) {
            return;
        }
        try {
            Resultado r = verificar();
            log.debug("Alertas da TI no Discord: {}", r);
        } catch (RuntimeException e) {
            log.warn("Falha ao conferir os alertas da TI para o Discord: {}", e.getMessage());
        }
    }

    /** Uma rodada: compara, grava o estado e envia (se não for a primeira). */
    public Resultado verificar() {
        if (!ativo || !glpi.configurado()) {
            return Resultado.DESLIGADO;
        }
        AlertasResponse alertas;
        try {
            alertas = ti.alertas();
        } catch (ServicoIndisponivelException e) {
            return Resultado.SEM_GLPI;
        }
        if (!alertas.fonteDisponivel()) {
            return Resultado.SEM_GLPI;
        }

        Map<AlertaEnviadoId, AlertasResponse.Ocorrencia> atuais = new LinkedHashMap<>();
        for (AlertasResponse.Grupo g : alertas.grupos()) {
            if (!tipos.contains(g.tipo())) continue;
            for (AlertasResponse.Ocorrencia o : g.itens()) {
                atuais.putIfAbsent(new AlertaEnviadoId(o.itemtype(), o.equipamentoId(), g.tipo()), o);
            }
        }
        List<AlertaEnviado> todos = enviados.findAll();
        boolean primeira = !jaRodou && todos.isEmpty();
        Map<AlertaEnviadoId, AlertaEnviado> salvos = todos.stream()
                .collect(Collectors.toMap(AlertaEnviado::chave, Function.identity()));
        Instant agora = clock.instant();

        List<String> linhas = new ArrayList<>();
        List<AlertaEnviado> mudados = new ArrayList<>();
        atuais.forEach((chave, o) -> {
            AlertaEnviado s = salvos.get(chave);
            if (s != null && s.aberto()) return; // já avisado
            if (s == null) {
                s = new AlertaEnviado(chave, agora, o.equipamento(), o.mensagem());
            } else {
                s.setDesde(agora);
                s.setResolvidoEm(null);
                s.setNome(o.equipamento());
                s.setMensagem(o.mensagem());
            }
            mudados.add(s);
            linhas.add(PREFIXO + nome(o.equipamento(), chave) + ": " + o.mensagem());
        });
        for (AlertaEnviado s : todos) {
            if (s.aberto() && tipos.contains(s.getTipo()) && !atuais.containsKey(s.chave())) {
                s.setResolvidoEm(agora);
                mudados.add(s);
                linhas.add("✅ TI Interna · " + nome(s.getNome(), s.chave()) + ": " + rotulo(s.getTipo()) + " resolvido");
            }
        }
        enviados.saveAll(mudados);
        jaRodou = true;

        if (primeira) {
            log.info("Alertas da TI: primeira execução, {} alerta(s) registrado(s) sem aviso no Discord", mudados.size());
            return Resultado.PRIMEIRA_EXECUCAO;
        }
        if (linhas.isEmpty()) {
            return Resultado.SEM_NOVIDADE;
        }
        discord.tiInterna(String.join("\n", linhas));
        return Resultado.ENVIADO;
    }

    private static String nome(String nome, AlertaEnviadoId chave) {
        return nome != null && !nome.isBlank() ? nome : chave.itemtype() + " #" + chave.glpiId();
    }

    static String rotulo(TipoAlerta t) {
        return switch (t) {
            case DISCO_CHEIO -> "disco cheio";
            case SEM_COLETA -> "sem coleta";
            case GARANTIA -> "garantia";
            case SEM_PATRIMONIO -> "sem patrimônio";
            case SOFTWARE_PROIBIDO -> "software proibido";
            case MONITOR_SEM_SERIE -> "monitor sem série";
        };
    }
}
