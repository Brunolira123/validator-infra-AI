package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.AlertaTi;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.StatusEquipamento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoAlerta;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Regras de alerta dos equipamentos. Classe pura: recebe os dados e o "agora", sem I/O nem relógio próprio.
 * Não há alerta de Windows Update: o GLPI não traz esse dado.
 */
public class RegrasAlerta {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** Monitor com série vazia ou só de zeros (o agente não leu a etiqueta). Some quando a série é preenchida. */
    public static final AlertaTi MONITOR_SEM_SERIE = new AlertaTi(TipoAlerta.MONITOR_SEM_SERIE, StatusEquipamento.ATENCAO,
            "Monitor sem número de série: confira a etiqueta");

    /**
     * Limites em app.ti.alertas.* e app.ti.softwares-proibidos.
     *
     * @param discoPct           uso a partir do qual um volume vira PROBLEMA
     * @param semColetaDias      dias sem coleta do agente para virar SEM_COLETA
     * @param garantiaDias       garantia vencendo em até tantos dias vira ATENCAO (vencida também)
     * @param semPatrimonio      false desliga o alerta de equipamento sem patrimônio
     * @param softwaresProibidos trechos de nome (sem maiúsculas) que viram ATENCAO quando instalados
     * @param semPatrimonioTipos itemtypes com alerta de sem patrimônio (app.ti.alertas.sem-patrimonio-tipos);
     *                           em periférico o patrimônio é opcional
     */
    public record Limites(int discoPct, int semColetaDias, int garantiaDias, boolean semPatrimonio,
                          List<String> softwaresProibidos, Set<String> semPatrimonioTipos) {

        public static final Set<String> TIPOS_PADRAO = Set.of("Computer", "Monitor");

        public Limites {
            softwaresProibidos = softwaresProibidos.stream()
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .map(s -> s.toLowerCase(Locale.ROOT))
                    .toList();
            semPatrimonioTipos = semPatrimonioTipos.stream().map(String::trim).filter(s -> !s.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
        }

        /** Com os tipos padrão (Computer e Monitor). */
        public Limites(int discoPct, int semColetaDias, int garantiaDias, boolean semPatrimonio, List<String> softwaresProibidos) {
            this(discoPct, semColetaDias, garantiaDias, semPatrimonio, softwaresProibidos, TIPOS_PADRAO);
        }
    }

    /**
     * O que as regras olham de um equipamento. volumes e softwares null = desconhecido (sem ficha): as regras
     * que dependem deles não disparam.
     */
    public record Dados(LocalDateTime ultimaColeta, List<Volume> volumes, LocalDate garantiaAte, String patrimonio,
                        List<Software> softwares, String itemtype) {

        /** Dados de um computador. */
        public Dados(LocalDateTime ultimaColeta, List<Volume> volumes, LocalDate garantiaAte, String patrimonio,
                     List<Software> softwares) {
            this(ultimaColeta, volumes, garantiaAte, patrimonio, softwares, "Computer");
        }

        public static Dados de(EquipamentoGlpi e) {
            boolean comFicha = e.softwares() != null;
            return new Dados(e.ultimaColeta(), comFicha ? e.discos() : null, e.garantiaAte(), e.patrimonio(), e.softwares());
        }
    }

    private final Limites limites;

    public RegrasAlerta(Limites limites) {
        this.limites = limites;
    }

    /** Alertas do mais grave para o menos grave. */
    public List<AlertaTi> avaliar(Dados d, LocalDateTime agora) {
        List<AlertaTi> alertas = new ArrayList<>();
        discoCheio(d, alertas);
        semColeta(d, agora, alertas);
        garantia(d, agora.toLocalDate(), alertas);
        semPatrimonio(d, alertas);
        softwareProibido(d, alertas);
        alertas.sort(Comparator.comparing(AlertaTi::nivel).reversed());
        return List.copyOf(alertas);
    }

    /** Alerta de sem patrimônio de um item que não é computador (ex.: monitor); vazio se o tipo não estiver na lista. */
    public java.util.Optional<AlertaTi> semPatrimonio(String itemtype, String patrimonio) {
        List<AlertaTi> alertas = new ArrayList<>();
        semPatrimonio(new Dados(null, null, null, patrimonio, null, itemtype), alertas);
        return alertas.stream().findFirst();
    }

    /** Algum tipo além de Computer tem o alerta de sem patrimônio? */
    public boolean semPatrimonioAlemDeComputador() {
        return limites.semPatrimonio() && limites.semPatrimonioTipos().stream().anyMatch(t -> !t.equals("Computer"));
    }

    /** O pior nível entre os alertas; OK sem alertas. */
    public static StatusEquipamento status(List<AlertaTi> alertas) {
        return alertas.stream().map(AlertaTi::nivel).max(Comparator.naturalOrder()).orElse(StatusEquipamento.OK);
    }

    private void discoCheio(Dados d, List<AlertaTi> alertas) {
        if (d.volumes() == null) return;
        List<Volume> cheios = d.volumes().stream()
                .filter(Volume::monitorado)
                .filter(v -> v.usoPct() != null && v.usoPct() >= limites.discoPct())
                .toList();
        if (cheios.isEmpty()) return;
        String lista = cheios.stream()
                .map(v -> rotulo(v) + " " + v.usoPct() + "%")
                .collect(Collectors.joining(", "));
        String mensagem = (cheios.size() == 1 ? "Disco cheio: " : "Discos cheios: ") + lista;
        alertas.add(new AlertaTi(TipoAlerta.DISCO_CHEIO, StatusEquipamento.PROBLEMA, mensagem));
    }

    private void semColeta(Dados d, LocalDateTime agora, List<AlertaTi> alertas) {
        if (d.ultimaColeta() == null) {
            alertas.add(new AlertaTi(TipoAlerta.SEM_COLETA, StatusEquipamento.SEM_COLETA, "Nenhuma coleta do agente GLPI"));
            return;
        }
        if (Duration.between(d.ultimaColeta(), agora).compareTo(Duration.ofDays(limites.semColetaDias())) > 0) {
            long dias = ChronoUnit.DAYS.between(d.ultimaColeta(), agora);
            alertas.add(new AlertaTi(TipoAlerta.SEM_COLETA, StatusEquipamento.SEM_COLETA,
                    "Sem coleta há " + dias + " dias (última em " + DATA_HORA.format(d.ultimaColeta()) + ")"));
        }
    }

    private void garantia(Dados d, LocalDate hoje, List<AlertaTi> alertas) {
        LocalDate ate = d.garantiaAte();
        if (ate == null) return;
        if (ate.isBefore(hoje)) {
            alertas.add(new AlertaTi(TipoAlerta.GARANTIA, StatusEquipamento.ATENCAO, "Garantia vencida em " + DATA.format(ate)));
        } else if (!ate.isAfter(hoje.plusDays(limites.garantiaDias()))) {
            long dias = ChronoUnit.DAYS.between(hoje, ate);
            String quando = dias == 0 ? "hoje" : dias == 1 ? "amanhã" : "em " + dias + " dias";
            alertas.add(new AlertaTi(TipoAlerta.GARANTIA, StatusEquipamento.ATENCAO,
                    "Garantia vence " + quando + " (" + DATA.format(ate) + ")"));
        }
    }

    private void semPatrimonio(Dados d, List<AlertaTi> alertas) {
        if (limites.semPatrimonio() && limites.semPatrimonioTipos().contains(d.itemtype())
                && (d.patrimonio() == null || d.patrimonio().isBlank())) {
            alertas.add(new AlertaTi(TipoAlerta.SEM_PATRIMONIO, StatusEquipamento.ATENCAO, "Sem patrimônio cadastrado"));
        }
    }

    private void softwareProibido(Dados d, List<AlertaTi> alertas) {
        if (d.softwares() == null || limites.softwaresProibidos().isEmpty()) return;
        Set<String> encontrados = new LinkedHashSet<>();
        for (Software s : d.softwares()) {
            String nome = s.nome().toLowerCase(Locale.ROOT);
            if (limites.softwaresProibidos().stream().anyMatch(nome::contains)) {
                encontrados.add(s.versao() != null ? s.nome() + " " + s.versao() : s.nome());
            }
        }
        if (encontrados.isEmpty()) return;
        alertas.add(new AlertaTi(TipoAlerta.SOFTWARE_PROIBIDO, StatusEquipamento.ATENCAO,
                "Software proibido instalado: " + String.join(", ", encontrados)));
    }

    private static String rotulo(Volume v) {
        return v.pontoMontagem() != null ? v.pontoMontagem() : v.nome();
    }
}
