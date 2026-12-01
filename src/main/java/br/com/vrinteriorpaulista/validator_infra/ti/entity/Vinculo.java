package br.com.vrinteriorpaulista.validator_infra.ti.entity;

/** Vínculo do responsável com a empresa; o texto por extenso entra no termo ({vinculo}). */
public enum Vinculo {

    CLT("colaborador(a) contratado(a) pelo regime CLT"),
    PJ("prestador(a) de serviços (pessoa jurídica)"),
    ESTAGIO("estagiário(a)"),
    OUTRO("prestador(a) de serviços");

    private final String extenso;

    Vinculo(String extenso) {
        this.extenso = extenso;
    }

    public String extenso() {
        return extenso;
    }

    /** @throws IllegalArgumentException (400) se não for CLT, PJ, ESTAGIO ou OUTRO */
    public static Vinculo de(String valor) {
        return de(valor, "responsavelVinculo");
    }

    /** @param campo nome do campo na mensagem de erro */
    public static Vinculo de(String valor, String campo) {
        for (Vinculo v : values()) {
            if (v.name().equalsIgnoreCase(valor.trim())) {
                return v;
            }
        }
        throw new IllegalArgumentException(campo + " deve ser CLT, PJ, ESTAGIO ou OUTRO");
    }
}
