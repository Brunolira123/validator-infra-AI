package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;

/**
 * Periférico, monitor ou impressora do GLPI.
 *
 * @param itemtype           Peripheral, Monitor ou Printer
 * @param tipo               tipo do GLPI (peripheraltypes_id) ou, sem ele, pelo nome; "Monitor" e "Impressora" nos outros
 * @param tipoOrigem         GLPI (veio do cadastro) ou NOME (classificado pelo nome)
 * @param computador         computador a que está ligado no GLPI; null se solto
 * @param responsavel        o do próprio item ou, sem ele, o do computador (responsavelHerdado=true)
 * @param departamento       ligado a um computador, o do computador; solto, o do responsável ou o do item
 * @param sala               obsoleto desde a 1.14.0: o mesmo que departamento; sai na próxima versão
 * @param origem            AGENTE (criado pelo inventário) ou MANUAL
 * @param oculto             ruído do agente (app.ti.perifericos-ignorar) ou tela do notebook; só vem com
 *                           incluirOcultos=true
 * @param motivoOculto       "ruído do agente" ou "tela do notebook"; null se visível
 * @param serieNaoInformada  monitor com série vazia ou só de zeros (gera o alerta MONITOR_SEM_SERIE)
 */
public record PerifericoDto(int id, String itemtype, String tipo, OrigemTipo tipoOrigem, String nome, String fabricante,
                            String modelo, String serie, String patrimonio, String estado, ComputadorRef computador,
                            ResponsavelDto responsavel, boolean responsavelHerdado, DepartamentoResumo departamento,
                            @Deprecated DepartamentoResumo sala, OrigemCadastro origem,
                            Aquisicao aquisicao, boolean oculto, String motivoOculto, boolean serieNaoInformada) {

    public enum OrigemTipo {GLPI, NOME}

    public enum OrigemCadastro {AGENTE, MANUAL}

    public record ComputadorRef(int id, String nome) {}
}
