package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.DocumentoFiscal;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;

import java.time.LocalDate;

/**
 * Responsável pelo bem: o colaborador (nome, documento e vínculo vêm do cadastro dele) e a entrega (desde,
 * observação), guardados no portal. documento sai sempre mascarado (***.456.789-** / **.345.678/0001-**); o
 * completo só vai para o termo em PDF.
 *
 * @param colaboradorId id em /api/ti/colaboradores
 * @param documentoTipo CPF ou CNPJ; null sem documento
 */
public record ResponsavelDto(Long colaboradorId, String nome, LocalDate desde, String observacao, String documento,
                             String documentoTipo, Vinculo vinculo) {

    public static ResponsavelDto de(Responsavel r, Colaborador c) {
        if (r == null) {
            return null;
        }
        String nome = c != null ? c.getNome() : r.getNomeLegado();
        String documento = c != null ? c.getDocumento() : null;
        return new ResponsavelDto(r.getColaboradorId(), nome, r.getDesde(), r.getObservacao(),
                DocumentoFiscal.mascarar(documento), DocumentoFiscal.tipo(documento), c != null ? c.getVinculo() : null);
    }
}
