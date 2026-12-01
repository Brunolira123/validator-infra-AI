package br.com.vrinteriorpaulista.validator_infra.ti.entity;

/**
 * CPF (11 dígitos) ou CNPJ (14 dígitos) do responsável, guardado só com os dígitos. Fora do termo em PDF o documento
 * sai sempre mascarado (***.456.789-** / **.345.678/0001-**).
 */
public final class DocumentoFiscal {

    private DocumentoFiscal() {
    }

    /**
     * Aceita com ou sem pontuação e devolve só os dígitos.
     *
     * @throws IllegalArgumentException (400) se não for um CPF ou CNPJ com dígitos verificadores válidos
     */
    public static String normalizar(String valor) {
        return normalizar(valor, "responsavelDocumento");
    }

    /** @param campo nome do campo na mensagem de erro */
    public static String normalizar(String valor, String campo) {
        String d = valor == null ? "" : valor.replaceAll("[.\\-/\\s]", "");
        boolean valido = d.matches("\\d+") && (d.length() == 11 ? cpfValido(d) : d.length() == 14 && cnpjValido(d));
        if (!valido) {
            throw new IllegalArgumentException(campo + " inválido: informe um CPF (11 dígitos) ou um CNPJ "
                    + "(14 dígitos) com os dígitos verificadores corretos");
        }
        return d;
    }

    /** CPF ou CNPJ, pelo tamanho; null sem documento. */
    public static String tipo(String digitos) {
        if (digitos == null) return null;
        return digitos.length() == 11 ? "CPF" : digitos.length() == 14 ? "CNPJ" : null;
    }

    /** 123.456.789-09 / 12.345.678/0001-90. */
    public static String formatar(String d) {
        if (d == null) return null;
        if (d.length() == 11) {
            return d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
        }
        if (d.length() == 14) {
            return d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12)
                    + "-" + d.substring(12);
        }
        return d;
    }

    /** ***.456.789-** / **.345.678/0001-**: o começo e os verificadores escondidos. */
    public static String mascarar(String d) {
        if (d == null) return null;
        if (d.length() == 11) {
            return "***." + d.substring(3, 6) + "." + d.substring(6, 9) + "-**";
        }
        if (d.length() == 14) {
            return "**." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12) + "-**";
        }
        return "***";
    }

    static boolean cpfValido(String d) {
        if (d.chars().distinct().count() == 1) return false; // 000.000.000-00, 111.111.111-11...
        return digito(d, 9, 10) == d.charAt(9) - '0' && digito(d, 10, 11) == d.charAt(10) - '0';
    }

    private static int digito(String d, int n, int pesoInicial) {
        int soma = 0;
        for (int i = 0; i < n; i++) {
            soma += (d.charAt(i) - '0') * (pesoInicial - i);
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }

    static boolean cnpjValido(String d) {
        if (d.chars().distinct().count() == 1) return false;
        int[] pesos1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int[] pesos2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        return digitoCnpj(d, pesos1) == d.charAt(12) - '0' && digitoCnpj(d, pesos2) == d.charAt(13) - '0';
    }

    private static int digitoCnpj(String d, int[] pesos) {
        int soma = 0;
        for (int i = 0; i < pesos.length; i++) {
            soma += (d.charAt(i) - '0') * pesos[i];
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }
}
