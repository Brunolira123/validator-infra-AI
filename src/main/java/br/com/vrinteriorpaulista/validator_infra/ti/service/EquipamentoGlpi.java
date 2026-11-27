package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Hardware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.InterfaceRede;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.SistemaOperacional;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemUsuario;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Um computador do GLPI já traduzido. Sem ficha (GLPI falhou e não havia cache), só o cabeçalho da lista vem
 * preenchido: hardware, sistema, aquisição e softwares ficam null e as listas vazias.
 *
 * @param softwares todos, inclusive das categorias ocultas; null quando não se sabe (sem ficha)
 */
public record EquipamentoGlpi(
        int id,
        String nome,
        String tipo,
        String fabricante,
        String modelo,
        String serie,
        String patrimonio,
        String usuario,
        OrigemUsuario usuarioOrigem,
        String local,
        LocalDateTime ultimaColeta,
        LocalDateTime ultimoBoot,
        Hardware hardware,
        List<Volume> discos,
        SistemaOperacional sistemaOperacional,
        List<Antivirus> antivirus,
        List<InterfaceRede> rede,
        Aquisicao aquisicao,
        List<Software> softwares
) {

    /** Uso do volume monitorado mais cheio; null se não há nenhum. */
    public Integer discoUsoPct() {
        return discos.stream()
                .filter(Volume::monitorado)
                .map(Volume::usoPct)
                .filter(Objects::nonNull)
                .max(Integer::compare)
                .orElse(null);
    }

    /** Nome e versão do SO numa linha, ex.: "Microsoft Windows 11 Pro 24H2". */
    public String sistema() {
        if (sistemaOperacional == null) {
            return null;
        }
        String texto = Stream.of(sistemaOperacional.nome(), sistemaOperacional.versao())
                .filter(Objects::nonNull)
                .collect(Collectors.joining(" "));
        return texto.isEmpty() ? null : texto;
    }

    public LocalDate garantiaAte() {
        return aquisicao != null ? aquisicao.garantiaAte() : null;
    }
}
