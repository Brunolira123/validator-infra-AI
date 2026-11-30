package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

/** O GLPI respondeu, mas recusou a gravação por outro motivo que não permissão. Vira 502. */
public class GlpiRecusouException extends RuntimeException {

    public GlpiRecusouException(String mensagem) {
        super(mensagem);
    }
}
