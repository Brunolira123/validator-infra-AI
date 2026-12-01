package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Item da lista e cabeçalho da ficha. Datas e horas no fuso de São Paulo, sem offset.
 *
 * @param tipo          tipo do computador; "Notebook" também quando o GLPI trouxe o tipo da dock (Docking Station...)
 * @param tipoOriginal  o tipo que veio do GLPI quando foi trocado por "Notebook"; senão null
 * @param patrimonio    número de inventário do GLPI (otherserial)
 * @param estado        estado do GLPI (State), ex.: "Em uso"
 * @param responsavel   cadastrado no portal; null se ninguém foi definido
 * @param usuarioLogado último usuário logado: o contact do GLPI sem o @HOST (o agente reescreve a cada coleta)
 * @param usuario       obsoleto desde a 1.11.0: usuário do GLPI (users_id) ou, sem ele, o logado. Use responsavel e
 *                      usuarioLogado; sai numa próxima versão
 * @param usuarioOrigem obsoleto desde a 1.11.0, acompanha usuario
 * @param departamento  do colaborador responsável ou, sem ele, o definido no item (origem COLABORADOR | ITEM); null
 *                      = sem departamento. Até a 1.13 era a sala da mesa no mapa
 * @param sala          obsoleto desde a 1.14.0: o mesmo que departamento; sai na próxima versão
 * @param discoUsoPct   uso do volume mais cheio (só volumes monitorados); null sem ficha
 * @param idadeAnos     anos completos desde a compra ou, sem ela, desde a data da BIOS; null sem nenhuma das duas
 */
public record EquipamentoResumoResponse(
        int id,
        String nome,
        String tipo,
        String tipoOriginal,
        String fabricante,
        String modelo,
        String serie,
        String patrimonio,
        String estado,
        ResponsavelDto responsavel,
        String usuarioLogado,
        @Deprecated String usuario,
        @Deprecated OrigemUsuario usuarioOrigem,
        String local,
        DepartamentoResumo departamento,
        @Deprecated DepartamentoResumo sala,
        LocalDateTime ultimaColeta,
        LocalDateTime ultimoBoot,
        String sistema,
        Integer discoUsoPct,
        LocalDate garantiaAte,
        Integer idadeAnos,
        OrigemIdade idadeOrigem,
        StatusEquipamento status,
        List<AlertaTi> alertas
) {
}
