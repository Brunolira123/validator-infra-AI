package br.com.vrinteriorpaulista.validator_infra.ti.glpi;

import br.com.vrinteriorpaulista.validator_infra.exception.ServicoIndisponivelException;

/**
 * O GLPI respondeu ERROR_RIGHT_MISSING numa leitura, mesmo depois de uma sessão nova. Vira 403 no endpoint que pediu
 * o dado (estados, fornecedores, tipos de periférico...). É um {@link ServicoIndisponivelException} para que as telas
 * que juntam vários dados (lista, resumo, alertas) sigam sem esse pedaço, como já fazem quando o GLPI está fora.
 */
public class GlpiSemPermissaoDeLeituraException extends ServicoIndisponivelException {

    public GlpiSemPermissaoDeLeituraException(String oQue, Throwable causa) {
        super(mensagem(oQue), causa);
    }

    static String mensagem(String oQue) {
        return "O usuário do portal no GLPI não tem permissão para ler " + oQue + ". Confira o perfil Portal no GLPI";
    }
}
