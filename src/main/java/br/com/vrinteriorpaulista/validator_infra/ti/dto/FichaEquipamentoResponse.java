package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Ficha completa: o cabeçalho da lista (achatado no mesmo nível) mais o detalhe. Bloco sem dado no GLPI vem com
 * os campos null ou lista vazia, nunca com erro.
 *
 * @param softwaresOcultos quantos softwares das categorias de sistema ficaram fora (0 com incluirSistema=true)
 */
@JsonPropertyOrder({"fonteDisponivel", "atualizadoEm"})
public record FichaEquipamentoResponse(
        boolean fonteDisponivel,
        Instant atualizadoEm,
        @JsonUnwrapped EquipamentoResumoResponse equipamento,
        Hardware hardware,
        List<Volume> discos,
        SistemaOperacional sistemaOperacional,
        List<Antivirus> antivirus,
        List<InterfaceRede> rede,
        Aquisicao aquisicao,
        List<Software> softwares,
        int softwaresOcultos
) {

    public record Hardware(Processador processador, Memoria memoria, List<DiscoFisico> discosFisicos, Bateria bateria) {}

    public record Processador(String modelo, Integer nucleos, Integer frequenciaMhz) {}

    public record Memoria(Integer totalMb, List<PenteMemoria> pentes) {}

    /** @param tipo como o GLPI descreve o pente, ex.: "DDR4 - 2667 - SODIMM" */
    public record PenteMemoria(String tipo, Integer tamanhoMb) {}

    public record DiscoFisico(String modelo, Integer capacidadeMb) {}

    public record Bateria(String modelo, LocalDate fabricadaEm, Integer capacidadeRealMwh) {}

    /**
     * Volume (partição), tamanhos em MB.
     *
     * @param monitorado false para partições sem letra/ponto de montagem real (recuperação, OEM) e sistemas de
     *                   arquivos virtuais: aparecem na ficha, mas não entram no discoUsoPct nem no alerta
     */
    public record Volume(String nome, String pontoMontagem, String sistemaArquivos, Long totalMb, Long livreMb,
                         Integer usoPct, boolean monitorado, Criptografia criptografia) {}

    public enum StatusCriptografia { CRIPTOGRAFADO, NAO_CRIPTOGRAFADO, PARCIAL }

    public record Criptografia(StatusCriptografia status, String ferramenta, String algoritmo) {}

    /** build: no Windows o agente grava o build completo (ex.: 26200.9974) no campo de service pack do GLPI. */
    public record SistemaOperacional(String nome, String versao, String edicao, String build, String arquitetura,
                                     String kernel, LocalDate instaladoEm) {}

    public record Antivirus(String nome, String fabricante, String versao, String versaoAssinatura, Boolean ativo,
                            Boolean atualizado, LocalDate expiraEm) {}

    /** @param tipo Ethernet, Wifi etc. (o grupo do GLPI sem o prefixo NetworkPort) */
    public record InterfaceRede(String nome, String tipo, String mac, List<String> ips) {}

    /**
     * Dados de compra (infocom do GLPI).
     *
     * @param garantiaAte início da garantia + meses; null sem garantia cadastrada ou vitalícia
     */
    public record Aquisicao(LocalDate dataCompra, String fornecedor, String notaFiscal, BigDecimal valor,
                            LocalDate garantiaInicio, Integer garantiaMeses, boolean garantiaVitalicia,
                            LocalDate garantiaAte) {}

    public record Software(String nome, String versao, String categoria) {}
}
