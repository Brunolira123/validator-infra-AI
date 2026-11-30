package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

/** O GLPI negou a operação por falta de direito do perfil do usuário do portal. Vira 403. */
public class GlpiSemPermissaoException extends RuntimeException {

    public GlpiSemPermissaoException(String mensagem) {
        super(mensagem);
    }
}
