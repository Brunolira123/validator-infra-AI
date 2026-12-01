package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.DocumentoFiscal;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;

import java.time.LocalDate;

/**
 * Responsável pelo equipamento, cadastrado no portal (o GLPI não guarda). documento sai sempre mascarado
 * (***.456.789-** / **.345.678/0001-**); o completo só vai para o termo em PDF.
 *
 * @param documentoTipo CPF ou CNPJ; null sem documento
 */
public record ResponsavelDto(String nome, LocalDate desde, String observacao, String documento, String documentoTipo,
                             Vinculo vinculo) {

    public static ResponsavelDto de(Responsavel r) {
        return r == null ? null : new ResponsavelDto(r.getNome(), r.getDesde(), r.getObservacao(),
                DocumentoFiscal.mascarar(r.getDocumento()), DocumentoFiscal.tipo(r.getDocumento()), r.getVinculo());
    }
}
