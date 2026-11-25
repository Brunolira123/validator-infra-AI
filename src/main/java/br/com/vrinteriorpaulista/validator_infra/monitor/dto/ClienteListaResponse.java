package br.com.vrinteriorpaulista.validator_infra.monitor.dto;

import br.com.vrinteriorpaulista.validator_infra.monitor.entity.AmbienteCliente;
import br.com.vrinteriorpaulista.validator_infra.monitor.entity.ContainerAmbiente;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Item da lista única de clientes (Monitoramento + Suporte). Os campos de id até consistenciaAutomatica são os
 * do ClienteMonitoradoResponse, na mesma forma, para a tela antiga continuar funcionando até o front migrar.
 */
public record ClienteListaResponse(
        Long id,
        String nome,
        String cnpj,
        boolean ativo,
        SituacaoCliente situacao,
        Instant ultimoContato,
        String versaoAgente,
        /** Recebimento da última execução (agendada ou sob demanda). */
        Instant ultimaExecucaoEm,
        long totalLojas,
        long lojasComFalha,
        /** Da última execução. */
        String versaoBanco,
        Boolean encerramentoAutomatico,
        Boolean consistenciaAutomatica,
        /** Verificações da última execução, se ela chegou hoje (fuso app.monitor.fuso); null se não houve. */
        ResumoExecucao hoje,
        /** Null se o agente nunca enviou o ambiente. */
        Ambiente ambiente,
        String versaoAlvoAgente,
        boolean piloto,
        /** Null se o vrip-updater nunca consultou o portal. */
        SuporteClienteResponse.Updater updater,
        /** Null enquanto o cliente está ativo. */
        Desativacao desativacao,
        /** Última tentativa do vrip-updater, como em GET /api/monitor/suporte/clientes; null se nunca houve. */
        SuporteClienteResponse.UltimaAtualizacao ultimaAtualizacao,
        /** Mesmo formato do hoje, mas da última execução de qualquer dia; null se o agente nunca enviou. */
        ResumoExecucao ultimaExecucao
) {
    public record ResumoExecucao(Instant execucaoEm, boolean ok, String erro, long totalLojas, long lojasComFalha,
                       /** Por tipo de verificação, em ordem alfabética. */
                       List<Verificacao> verificacoes) {}

    /** lojas: quantas lojas rodaram essa verificação; falhas: em quantas ela falhou. */
    public record Verificacao(String tipo, long lojas, long falhas) {}

    /**
     * Containers com o label vrip.monitor.ignorar=true não chegam aqui: o agente já os deixa fora da foto, então
     * total, parados, nomesParados e containers nunca os contam.
     */
    public record Ambiente(Instant coletadoEm, boolean dockerDisponivel, String erro,
                           int total, long rodando, long parados,
                           /** Nomes dos parados em ordem alfabética, no máximo 5; parados continua sendo o total. */
                           List<String> nomesParados,
                           /** Todos os containers da foto: parados primeiro e, dentro de cada grupo, por nome. */
                           List<Container> containers) {
        public static final int MAX_NOMES_PARADOS = 5;

        private static final Comparator<String> POR_NOME =
                String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

        public static Ambiente from(AmbienteCliente a) {
            if (a == null) return null;
            long rodando = a.getContainers().stream().filter(ContainerAmbiente::rodando).count();
            int total = a.getContainers().size();
            List<String> nomesParados = a.getContainers().stream()
                    .filter(c -> !c.rodando())
                    .map(ContainerAmbiente::nome)
                    .sorted(POR_NOME)
                    .limit(MAX_NOMES_PARADOS)
                    .toList();
            List<Container> containers = a.getContainers().stream()
                    .sorted(Comparator.comparing(ContainerAmbiente::rodando)
                            .thenComparing(ContainerAmbiente::nome, POR_NOME))
                    .map(c -> new Container(c.nome(), c.rodando() ? EstadoContainer.RODANDO : EstadoContainer.PARADO))
                    .toList();
            return new Ambiente(a.getColetadoEm(), a.getDockerDisponivel(), a.getErro(), total, rodando,
                    total - rodando, nomesParados, containers);
        }
    }

    public record Container(String nome, EstadoContainer estado) {}

    /** O agente só informa se o container está rodando: qualquer outro estado do Docker vira PARADO. */
    public enum EstadoContainer { RODANDO, PARADO }

    public record Desativacao(Instant em, Long porId, String porNome, String motivo) {}
}
