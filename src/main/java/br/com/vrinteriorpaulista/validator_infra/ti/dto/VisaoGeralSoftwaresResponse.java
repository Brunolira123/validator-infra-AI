package br.com.vrinteriorpaulista.validator_infra.ti.dto;

import java.time.Instant;
import java.util.List;

/**
 * Softwares de todos os computadores, juntos pelo nome normalizado (sem a versão, sem "(x64)", sem diferença de
 * maiúsculas) e agrupados por app.ti.softwares-grupos, com Outros por último. Só grupos com algum programa.
 *
 * @param totalComputadores computadores cujo inventário foi lido
 */
public record VisaoGeralSoftwaresResponse(boolean fonteDisponivel, Instant atualizadoEm, int totalProgramas,
                                          int totalComputadores, List<Grupo> grupos) {

    /** @param programas do mais instalado para o menos; empate por nome */
    public record Grupo(String grupo, int totalProgramas, List<Programa> programas) {}

    /**
     * @param computadores quantos PCs têm o programa
     * @param versoes      versões encontradas, da mais nova para a mais antiga
     */
    public record Programa(String nome, int computadores, List<String> versoes) {}
}
