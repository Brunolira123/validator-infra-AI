package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.OrigemEvento;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico.TipoEvento;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Traduz o _logs do GLPI (with_logs=true) para eventos em português. Classe pura.
 * <p>
 * O _logs vem como objeto indexado pelo id da linha de glpi_logs: linked_action diz o que houve,
 * itemtype_link o tipo de componente ou subitem, id_search_option o campo alterado e old_value/new_value os
 * valores, com " (id)" no fim dos dropdowns. user_name vem como "glpi (2)" ou "inventory"; date_mod no fuso do GLPI.
 * <p>
 * A maior parte do histórico é ruído do inventário (softwares, VMs, antivírus, portas de rede, data da última
 * coleta). Entram só, por lista fechada:
 * <ul>
 *   <li>componentes (linked_action 1 adicionado, 2 atualizado, 3 removido) de memória, disco, processador e
 *   placa de vídeo. Removido e adicionado com o mesmo nome no mesmo minuto é o inventário redescobrindo a peça e
 *   some; com nomes diferentes vira "Disco trocado: A → B";</li>
 *   <li>campos do computador (linked_action 0) pelo id_search_option: 1 nome, 3 local, 5 série, 6 patrimônio,
 *   7 usuário logado, 31 estado, 70 usuário no GLPI;</li>
 *   <li>infocom (linked_action 17, 18, 19 com itemtype_link Infocom).</li>
 * </ul>
 * Sem direito de ler o histórico, o GLPI devolve {"error": 401, ...} no lugar e não há eventos.
 */
final class HistoricoGlpi {

    // Log::HISTORY_* do GLPI
    private static final int CAMPO = 0;
    private static final int ADICIONA_COMPONENTE = 1;
    private static final int ALTERA_COMPONENTE = 2;
    private static final int REMOVE_COMPONENTE = 3;
    private static final int ADICIONA_SUBITEM = 17;
    private static final int ALTERA_SUBITEM = 18;
    private static final int REMOVE_SUBITEM = 19;

    /** Componente do GLPI: rótulo e se é feminino (para "adicionada"/"adicionado"). */
    private record Rotulo(String nome, boolean feminino) {
        String participio(String verbo) {
            return verbo + (feminino ? "a" : "o");
        }
    }

    private static final Map<String, Rotulo> COMPONENTES = Map.of(
            "DeviceMemory", new Rotulo("Memória", true),
            "DeviceHardDrive", new Rotulo("Disco", false),
            "DeviceProcessor", new Rotulo("Processador", false),
            "DeviceGraphicCard", new Rotulo("Placa de vídeo", true));

    /** id_search_option dos campos de Computer que entram na linha do tempo. */
    private record Campo(String nome, TipoEvento tipo) {}

    private static final Map<Integer, Campo> CAMPOS = Map.of(
            1, new Campo("Nome", TipoEvento.PATRIMONIO),
            3, new Campo("Local", TipoEvento.PATRIMONIO),
            5, new Campo("Número de série", TipoEvento.PATRIMONIO),
            6, new Campo("Patrimônio", TipoEvento.PATRIMONIO),
            7, new Campo("Usuário logado", TipoEvento.USUARIO),
            31, new Campo("Estado", TipoEvento.PATRIMONIO),
            70, new Campo("Usuário no GLPI", TipoEvento.USUARIO));

    private HistoricoGlpi() {
    }

    /**
     * @param logs     _logs do computador
     * @param devices  _devices do computador, para achar o tamanho do pente ou do disco que foi adicionado
     * @param fusoGlpi fuso do date_mod
     * @param fuso     fuso dos eventos devolvidos
     */
    static List<EventoHistorico> eventos(JsonNode logs, JsonNode devices, ZoneId fusoGlpi, ZoneId fuso) {
        List<Linha> linhas = new ArrayList<>();
        for (JsonNode l : MapeadorGlpi.itens(logs)) {
            if (!l.isObject()) continue; // {"error": 401, "message": ...} sem direito de ler o histórico
            LocalDateTime em = MapeadorGlpi.dataHora(l, "date_mod");
            if (em == null) continue;
            Linha linha = new Linha(em.atZone(fusoGlpi).withZoneSameInstant(fuso).toLocalDateTime(),
                    l.path("linked_action").asInt(-1), tipoLigado(l), l.path("id_search_option").asInt(0),
                    valor(l, "old_value"), valor(l, "new_value"), valor(l, "user_name"));
            if (interessa(linha)) linhas.add(linha);
        }

        List<EventoHistorico> eventos = new ArrayList<>();
        juntarTrocas(linhas, eventos);
        for (Linha l : linhas) {
            eventos.add(traduzir(l, devices));
        }
        return eventos;
    }

    private static boolean interessa(Linha l) {
        return switch (l.acao()) {
            case ADICIONA_COMPONENTE, ALTERA_COMPONENTE, REMOVE_COMPONENTE -> COMPONENTES.containsKey(l.tipo());
            case CAMPO -> l.tipo().isEmpty() && CAMPOS.containsKey(l.campo())
                    && !Objects.equals(l.antes(), l.depois());
            case ADICIONA_SUBITEM, ALTERA_SUBITEM, REMOVE_SUBITEM -> "Infocom".equals(l.tipo());
            default -> false;
        };
    }

    /**
     * Removidos e adicionados do mesmo tipo no mesmo minuto (um inventário): os de mesmo nome são a peça
     * redescoberta e somem; sobrando um de cada, vira "Disco trocado: A → B".
     */
    private static void juntarTrocas(List<Linha> linhas, List<EventoHistorico> eventos) {
        Map<String, List<Linha>> porMinutoETipo = new LinkedHashMap<>();
        for (Linha l : linhas) {
            if (l.acao() == ADICIONA_COMPONENTE || l.acao() == REMOVE_COMPONENTE) {
                porMinutoETipo.computeIfAbsent(l.em().truncatedTo(ChronoUnit.MINUTES) + "|" + l.tipo(),
                        k -> new ArrayList<>()).add(l);
            }
        }
        for (List<Linha> grupo : porMinutoETipo.values()) {
            List<Linha> adicionados = new ArrayList<>(grupo.stream().filter(l -> l.acao() == ADICIONA_COMPONENTE).toList());
            List<Linha> removidos = new ArrayList<>(grupo.stream().filter(l -> l.acao() == REMOVE_COMPONENTE).toList());
            for (Linha antigo : List.copyOf(removidos)) {
                adicionados.stream().filter(n -> Objects.equals(n.depois(), antigo.antes())).findFirst().ifPresent(novo -> {
                    adicionados.remove(novo);
                    removidos.remove(antigo);
                    linhas.remove(novo);
                    linhas.remove(antigo);
                });
            }
            if (adicionados.size() == 1 && removidos.size() == 1) {
                Linha novo = adicionados.get(0);
                Linha antigo = removidos.get(0);
                Rotulo r = COMPONENTES.get(novo.tipo());
                eventos.add(new EventoHistorico(novo.em(), TipoEvento.COMPONENTE,
                        r.nome() + " " + r.participio("trocad") + ": " + mostrar(antigo.antes()) + " → " + mostrar(novo.depois()),
                        OrigemEvento.GLPI, novo.usuario()));
                linhas.remove(novo);
                linhas.remove(antigo);
            }
        }
    }

    private static EventoHistorico traduzir(Linha l, JsonNode devices) {
        String descricao;
        TipoEvento tipo = TipoEvento.COMPONENTE;
        Rotulo componente = COMPONENTES.get(l.tipo());
        switch (l.acao()) {
            case ADICIONA_COMPONENTE -> {
                String tamanho = tamanho(l.tipo(), l.depois(), devices);
                descricao = componente.nome() + (tamanho != null ? " " + tamanho : "") + " "
                        + componente.participio("adicionad") + (l.depois() != null ? " (" + l.depois() + ")" : "");
            }
            case REMOVE_COMPONENTE -> descricao = componente.nome() + " " + componente.participio("removid")
                    + (l.antes() != null ? " (" + l.antes() + ")" : "");
            case ALTERA_COMPONENTE -> descricao = componente.nome() + " " + componente.participio("atualizad") + ": "
                    + mostrar(numeroLegivel(l.tipo(), l.antes())) + " → " + mostrar(numeroLegivel(l.tipo(), l.depois()));
            case ADICIONA_SUBITEM, ALTERA_SUBITEM, REMOVE_SUBITEM -> {
                tipo = TipoEvento.PATRIMONIO;
                descricao = "Dados de compra " + (l.acao() == ADICIONA_SUBITEM ? "cadastrados"
                        : l.acao() == ALTERA_SUBITEM ? "alterados" : "removidos");
            }
            default -> { // CAMPO
                Campo campo = CAMPOS.get(l.campo());
                tipo = campo.tipo();
                Function<String, String> ajuste = l.campo() == 7 ? MapeadorGlpi::usuarioLogado : Function.identity();
                descricao = campo.nome() + ": " + mostrar(ajuste.apply(l.antes())) + " → " + mostrar(ajuste.apply(l.depois()));
            }
        }
        return new EventoHistorico(l.em(), tipo, descricao, OrigemEvento.GLPI, l.usuario());
    }

    /** "8 GB" do pente ou do disco com esse nome que está hoje no computador; null se não achar. */
    private static String tamanho(String tipo, String nome, JsonNode devices) {
        if (nome == null || devices == null) {
            return null;
        }
        String chave = tipo.equals("DeviceMemory") ? "Item_DeviceMemory" : tipo.equals("DeviceHardDrive") ? "Item_DeviceHardDrive" : null;
        if (chave == null) {
            return null;
        }
        String campoNome = tipo.equals("DeviceMemory") ? "devicememories_id" : "deviceharddrives_id";
        String campoTamanho = tipo.equals("DeviceMemory") ? "size" : "capacity";
        for (JsonNode d : MapeadorGlpi.itens(devices.path(chave))) {
            if (nome.equals(MapeadorGlpi.texto(d, campoNome))) {
                Long mb = MapeadorGlpi.longo(d, campoTamanho);
                return mb != null && mb > 0 ? gb(tipo, mb) : null;
            }
        }
        return null;
    }

    /** Memória em GiB (8192 MB = 8 GB), disco em GB do fabricante (240057 MB = 240 GB). */
    private static String gb(String tipo, long mb) {
        long gb = Math.round(tipo.equals("DeviceMemory") ? mb / 1024.0 : mb / 1000.0);
        return gb + " GB";
    }

    private static String numeroLegivel(String tipo, String valor) {
        if (valor == null || !valor.matches("\\d+") || !(tipo.equals("DeviceMemory") || tipo.equals("DeviceHardDrive"))) {
            return valor;
        }
        long mb = Long.parseLong(valor);
        return mb >= 1000 ? gb(tipo, mb) : valor;
    }

    /** "DeviceMemory", "Item_DeviceMemory" ou "DeviceMemory#size" viram "DeviceMemory". */
    private static String tipoLigado(JsonNode l) {
        String tipo = l.path("itemtype_link").asString("");
        int cerquilha = tipo.indexOf('#');
        if (cerquilha >= 0) tipo = tipo.substring(0, cerquilha);
        if (tipo.startsWith("Item_Device")) tipo = tipo.substring("Item_".length());
        return tipo;
    }

    /** Texto sem o " (12)" que o GLPI põe no fim dos dropdowns e do user_name; vazio vira null. */
    private static String valor(JsonNode l, String campo) {
        String v = MapeadorGlpi.texto(l, campo);
        if (v == null) return null;
        v = v.replaceFirst("\\s*\\(\\d+\\)$", "").trim();
        return v.isEmpty() || v.equals("&nbsp;") ? null : v;
    }

    private static String mostrar(String valor) {
        return valor == null ? "—" : valor;
    }

    private record Linha(LocalDateTime em, int acao, String tipo, int campo, String antes, String depois, String usuario) {}
}
