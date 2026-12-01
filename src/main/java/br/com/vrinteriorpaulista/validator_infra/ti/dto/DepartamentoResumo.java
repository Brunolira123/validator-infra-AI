package br.com.vrinteriorpaulista.validator_infra.ti.dto;

/**
 * Departamento de um bem. Regra: o do colaborador responsável (COLABORADOR); sem responsável (ou com um colaborador
 * sem departamento), o definido no próprio item (ITEM); sem nenhum dos dois, o bem fica sem departamento (null). O
 * periférico, monitor ou impressora ligado a um computador segue o computador.
 */
public record DepartamentoResumo(Long id, String nome, String cor, Origem origem) {

    public static final String SEM_DEPARTAMENTO = "Sem departamento";

    public enum Origem {COLABORADOR, ITEM}
}
