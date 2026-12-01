package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.EventoHistorico;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Antivirus;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Aquisicao;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Hardware;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.InterfaceRede;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.SistemaOperacional;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Software;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.FichaEquipamentoResponse.Volume;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemIdade;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.OrigemUsuario;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Um computador do GLPI já traduzido. Sem inventário (GLPI falhou e não havia cache), só o cabeçalho da lista vem
 * preenchido: hardware, aquisição e softwares ficam null e as listas vazias.
 *
 * @param tipo          tipo do computador; "Notebook" quando o GLPI trouxe o tipo da dock (TipoComputador)
 * @param tipoOriginal  o tipo que veio do GLPI, só quando foi trocado por "Notebook"; senão null
 * @param usuario       users_id do GLPI ou, sem ele, o usuário logado (campo obsoleto do contrato)
 * @param usuarioLogado contact do GLPI sem o @HOST
 * @param softwares     todos, inclusive das categorias ocultas; null quando não se sabe (sem inventário)
 * @param eventos       histórico do GLPI já traduzido; vazio fora da ficha ou sem direito de ler o histórico
 */
public record EquipamentoGlpi(
        int id,
        String nome,
        String tipo,
        String tipoOriginal,
        String fabricante,
        String modelo,
        String serie,
        String patrimonio,
        String estado,
        String usuario,
        OrigemUsuario usuarioOrigem,
        String usuarioLogado,
        String local,
        LocalDateTime ultimaColeta,
        LocalDateTime ultimoBoot,
        Hardware hardware,
        List<Volume> discos,
        SistemaOperacional sistemaOperacional,
        List<Antivirus> antivirus,
        List<InterfaceRede> rede,
        Aquisicao aquisicao,
        List<Software> softwares,
        List<EventoHistorico> eventos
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

    /** Nome e versão do SO numa linha, ex.: "Microsoft Windows 11 Pro 25H2". */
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

    /** Origem da idade: a data de compra ou, sem ela, a data da BIOS. */
    public OrigemIdade idadeOrigem() {
        if (aquisicao != null && aquisicao.dataCompra() != null) {
            return OrigemIdade.COMPRA;
        }
        return dataBios() != null ? OrigemIdade.BIOS : null;
    }

    /** Anos completos até hoje; null sem data de compra nem da BIOS. */
    public Integer idadeAnos(LocalDate hoje) {
        OrigemIdade origem = idadeOrigem();
        if (origem == null) {
            return null;
        }
        LocalDate desde = origem == OrigemIdade.COMPRA ? aquisicao.dataCompra() : dataBios();
        return desde.isAfter(hoje) ? 0 : Period.between(desde, hoje).getYears();
    }

    /** Mais de 5 anos: o 5º aniversário da data de origem já passou. */
    public boolean maisDe(int anos, LocalDate hoje) {
        OrigemIdade origem = idadeOrigem();
        if (origem == null) {
            return false;
        }
        LocalDate desde = origem == OrigemIdade.COMPRA ? aquisicao.dataCompra() : dataBios();
        return desde.plusYears(anos).isBefore(hoje);
    }

    private LocalDate dataBios() {
        return hardware != null && hardware.firmware() != null ? hardware.firmware().data() : null;
    }
}
