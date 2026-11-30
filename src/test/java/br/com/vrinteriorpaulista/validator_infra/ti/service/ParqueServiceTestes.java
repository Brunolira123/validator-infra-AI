package br.com.vrinteriorpaulista.validator_infra.ti.service;

/** Acesso dos testes de outros pacotes ao que é package-private no ParqueService. */
public final class ParqueServiceTestes {

    private ParqueServiceTestes() {
    }

    public static String celula(String valor) {
        return ParqueService.celula(valor);
    }
}
