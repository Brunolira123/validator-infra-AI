package br.com.vrinteriorpaulista.validator_infra.ti.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentoFiscalTest {

    @Test
    void cpfECnpjValidosComOuSemPontuacaoViramSoDigitos() {
        assertThat(DocumentoFiscal.normalizar("123.456.789-09")).isEqualTo("12345678909");
        assertThat(DocumentoFiscal.normalizar("12345678909")).isEqualTo("12345678909");
        assertThat(DocumentoFiscal.normalizar("12.345.678/0001-95")).isEqualTo("12345678000195");
        assertThat(DocumentoFiscal.normalizar("52037724000103")).isEqualTo("52037724000103");
    }

    @Test
    void digitoVerificadorErradoOuTamanhoErradoERecusado() {
        for (String invalido : new String[]{"123.456.789-00", "111.111.111-11", "12.345.678/0001-90",
                "00000000000000", "1234567890", "123456789012", "abc.def.ghi-jk", ""}) {
            assertThatThrownBy(() -> DocumentoFiscal.normalizar(invalido)).as(invalido)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("responsavelDocumento inválido");
        }
    }

    @Test
    void mascaraTipoEFormato() {
        assertThat(DocumentoFiscal.mascarar("12345678909")).isEqualTo("***.456.789-**");
        assertThat(DocumentoFiscal.mascarar("12345678000195")).isEqualTo("**.345.678/0001-**");
        assertThat(DocumentoFiscal.mascarar(null)).isNull();
        assertThat(DocumentoFiscal.tipo("12345678909")).isEqualTo("CPF");
        assertThat(DocumentoFiscal.tipo("12345678000195")).isEqualTo("CNPJ");
        assertThat(DocumentoFiscal.tipo(null)).isNull();
        assertThat(DocumentoFiscal.formatar("12345678909")).isEqualTo("123.456.789-09");
        assertThat(DocumentoFiscal.formatar("12345678000195")).isEqualTo("12.345.678/0001-95");
    }
}
