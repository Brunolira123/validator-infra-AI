package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.ResponsavelDto;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Colaborador;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Departamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ItemDepartamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Responsavel;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Vinculo;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ItemDepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ResponsavelRepository;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * O que o portal guarda sobre cada bem: responsável (ti.responsavel → ti.colaborador) e departamento
 * (do colaborador ou de ti.item_departamento). Lido de uma vez por tela, sem uma consulta por item.
 */
@Component
public class VinculosTi {

    private final ResponsavelRepository responsaveis;
    private final ColaboradorRepository colaboradores;
    private final ItemDepartamentoRepository itensDepartamento;
    private final DepartamentoRepository departamentos;

    public VinculosTi(ResponsavelRepository responsaveis, ColaboradorRepository colaboradores,
                      ItemDepartamentoRepository itensDepartamento, DepartamentoRepository departamentos) {
        this.responsaveis = responsaveis;
        this.colaboradores = colaboradores;
        this.itensDepartamento = itensDepartamento;
        this.departamentos = departamentos;
    }

    public Retrato carregar() {
        return new Retrato(
                responsaveis.findAll().stream().collect(Collectors.toMap(Responsavel::chave, Function.identity())),
                colaboradores.findAll().stream().collect(Collectors.toMap(Colaborador::getId, Function.identity())),
                itensDepartamento.findAll().stream().collect(Collectors.toMap(ItemDepartamento::chave, Function.identity())),
                departamentos.findAll().stream().collect(Collectors.toMap(Departamento::getId, Function.identity())));
    }

    /** Responsável de um bem: a entrega (desde, observação) e o colaborador. */
    public record Dono(Responsavel responsavel, Colaborador colaborador) {

        public Long colaboradorId() {
            return responsavel.getColaboradorId();
        }

        public String nome() {
            return colaborador != null ? colaborador.getNome() : responsavel.getNomeLegado();
        }

        /** só dígitos; o completo só vai para o termo em PDF */
        public String documento() {
            return colaborador != null ? colaborador.getDocumento() : null;
        }

        public Vinculo vinculo() {
            return colaborador != null ? colaborador.getVinculo() : null;
        }

        public ResponsavelDto dto() {
            return ResponsavelDto.de(responsavel, colaborador);
        }
    }

    public record Retrato(Map<ResponsavelId, Responsavel> responsaveis, Map<Long, Colaborador> colaboradores,
                          Map<ResponsavelId, ItemDepartamento> itens, Map<Long, Departamento> departamentos) {

        public Dono dono(String itemtype, int id) {
            Responsavel r = responsaveis.get(new ResponsavelId(itemtype, id));
            return r == null ? null : new Dono(r, r.getColaboradorId() == null ? null : colaboradores.get(r.getColaboradorId()));
        }

        /** Colaborador responsável > o definido no item > sem departamento (null). */
        public DepartamentoResumo departamento(String itemtype, int id, Dono dono) {
            DepartamentoResumo doColaborador = dono != null ? doColaborador(dono.colaborador()) : null;
            if (doColaborador != null) {
                return doColaborador;
            }
            ItemDepartamento i = itens.get(new ResponsavelId(itemtype, id));
            return i == null ? null : resumo(departamentos.get(i.getDepartamentoId()), DepartamentoResumo.Origem.ITEM);
        }

        public DepartamentoResumo doColaborador(Colaborador c) {
            return c == null || c.getDepartamentoId() == null ? null
                    : resumo(departamentos.get(c.getDepartamentoId()), DepartamentoResumo.Origem.COLABORADOR);
        }

        private static DepartamentoResumo resumo(Departamento d, DepartamentoResumo.Origem origem) {
            return d == null ? null : new DepartamentoResumo(d.getId(), d.getNome(), d.getCor(), origem);
        }
    }
}
