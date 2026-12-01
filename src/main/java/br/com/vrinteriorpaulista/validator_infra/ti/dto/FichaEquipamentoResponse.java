package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Ficha completa: o cabeçalho da lista (achatado no mesmo nível) mais o detalhe. Bloco sem dado no GLPI vem com
 * os campos null ou lista vazia, nunca com erro.
 *
 * @param estadoId         id do estado no GLPI (para o formulário de patrimônio); null sem estado
 * @param softwaresOcultos quantos softwares das categorias de sistema ficaram fora (0 com incluirSistema=true)
 * @param discos           volumes monitorados (entram no alerta de disco cheio) e unidades de nuvem
 * @param discosSistema    os outros: recuperação, DELLSUPPORT, partições sem letra e volumes com menos de 2 GB
 * @param softwaresOcultos quantos softwares ficaram fora (categorias de sistema e o grupo Componentes); 0 com
 *                         incluirSistema=true
 * @param contagemPorGrupo softwares visíveis por grupo, na ordem de app.ti.softwares-grupos, Outros por último;
 *                         só grupos com algum software, sem Componentes e sem Drivers
 * @param gruposQueImportam os grupos dos "softwares que importam", na ordem de exibição: VR Software, Office,
 *                         Navegadores, Acesso remoto, Banco de dados, Segurança, Desenvolvimento
 * @param historico        até 20 eventos, do mais novo para o mais antigo: histórico do GLPI e alterações feitas
 *                         pelo portal numa linha do tempo só
 * @param perifericos      periféricos, monitores e impressoras ligados ao computador (_connections), sem o ruído do
 *                         agente; monitores com tipo "Monitor"
 * @param perifericosOcultos ruído do agente ligado a este computador (leitor de cartão, hub USB...)
 */
@JsonPropertyOrder({"fonteDisponivel", "atualizadoEm"})
public record FichaEquipamentoResponse(
        boolean fonteDisponivel,
        Instant atualizadoEm,
        @JsonUnwrapped EquipamentoResumoResponse equipamento,
        Integer estadoId,
        Hardware hardware,
        List<Volume> discos,
        List<Volume> discosSistema,
        SistemaOperacional sistemaOperacional,
        List<Antivirus> antivirus,
        List<InterfaceRede> rede,
        Aquisicao aquisicao,
        List<Software> softwares,
        int softwaresOcultos,
        Map<String, Integer> contagemPorGrupo,
        List<String> gruposQueImportam,
        List<EventoHistorico> historico,
        List<PerifericoDto> perifericos,
        int perifericosOcultos
) {

    /**
     * @param placasVideo sem os adaptadores virtuais (Parsec, Microsoft Basic Display etc.)
     * @param firmware    BIOS/UEFI; versão e data vêm do modelo do firmware no GLPI
     * @param monitores   monitores conectados (with_connections); vazio se o GLPI não tiver nenhum ligado ao PC
     */
    public record Hardware(Processador processador, Memoria memoria, List<DiscoFisico> discosFisicos, Bateria bateria,
                           List<PlacaVideo> placasVideo, Firmware firmware, List<Monitor> monitores) {}

    /**
     * @param modelo      como o GLPI grava, ex.: "Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz"
     * @param modeloCurto sem fabricante, (R), (TM), "CPU", "Processor" e a frequência, ex.: "Core i5-8265U",
     *                    "Ryzen 5 5500U"
     */
    public record Processador(String modelo, String modeloCurto, Integer nucleos, Integer frequenciaMhz) {}

    public record Memoria(Integer totalMb, List<PenteMemoria> pentes) {}

    /** @param tipo como o GLPI descreve o pente, ex.: "DDR4 - 2667 - SODIMM" */
    public record PenteMemoria(String tipo, Integer tamanhoMb) {}

    /** @param tipo SSD ou HDD deduzido pelo modelo; null quando o modelo não diz */
    public record DiscoFisico(String modelo, Integer capacidadeMb, TipoDisco tipo) {}

    public enum TipoDisco { SSD, HDD }

    public record Bateria(String modelo, LocalDate fabricadaEm, Integer capacidadeRealMwh) {}

    /** @param memoriaMb null quando o GLPI não informa (0) */
    public record PlacaVideo(String modelo, Integer memoriaMb) {}

    /** @param data data da versão instalada da BIOS (não a de fabricação do PC) */
    public record Firmware(String nome, String fabricante, String versao, LocalDate data) {}

    public record Monitor(String nome, String fabricante, BigDecimal polegadas) {}

    /**
     * Volume (partição), tamanhos em MB. Volumes com 0 MB não vêm.
     *
     * @param monitorado false para partições sem letra/ponto de montagem real (recuperação, OEM), volumes com menos
     *                   de 2 GB, sistemas de arquivos virtuais e unidades de nuvem: não entram no discoUsoPct nem no
     *                   alerta. Na ficha, os não monitorados que não são nuvem vão para discosSistema
     * @param nuvem      unidade do Google Drive (o espaço mostrado é o do disco local que guarda o cache)
     */
    public record Volume(String nome, String pontoMontagem, String sistemaArquivos, Long totalMb, Long livreMb,
                         Integer usoPct, boolean monitorado, boolean nuvem, Criptografia criptografia) {}

    public enum StatusCriptografia { CRIPTOGRAFADO, NAO_CRIPTOGRAFADO, PARCIAL }

    public record Criptografia(StatusCriptografia status, String ferramenta, String algoritmo) {}

    /** build: no Windows o agente grava o build completo (ex.: 26200.9974) no campo de service pack do GLPI. */
    public record SistemaOperacional(String nome, String versao, String edicao, String build, String arquitetura,
                                     String kernel, LocalDate instaladoEm) {}

    public record Antivirus(String nome, String fabricante, String versao, String versaoAssinatura, Boolean ativo,
                            Boolean atualizado, LocalDate expiraEm) {}

    /**
     * Só interfaces com algum IP.
     *
     * @param tipo Ethernet, Wifi etc. (o grupo do GLPI sem o prefixo NetworkPort)
     * @param ipv6 sem os link-local (fe80::)
     */
    public record InterfaceRede(String nome, String tipo, String mac, List<String> ipv4, List<String> ipv6) {}

    /**
     * Dados de compra (infocom do GLPI).
     *
     * @param garantiaAte início da garantia + meses; null sem garantia cadastrada ou vitalícia
     */
    public record Aquisicao(LocalDate dataCompra, String fornecedor, String notaFiscal, BigDecimal valor,
                            LocalDate garantiaInicio, Integer garantiaMeses, boolean garantiaVitalicia,
                            LocalDate garantiaAte) {}

    /** @param grupo de app.ti.softwares-grupos ("Outros" se nenhum padrão casar) */
    public record Software(String nome, String versao, String categoria, String grupo) {}
}
