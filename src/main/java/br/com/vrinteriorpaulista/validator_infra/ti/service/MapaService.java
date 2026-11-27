package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.MesaDto;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Mesa;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.MesaRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mapa das mesas (tabela ti.mesa). Não consulta nem grava no GLPI; o glpiId não é conferido lá, para o mapa
 * continuar editável com o GLPI fora do ar. Fica desligado junto com o resto do módulo.
 */
@Service
public class MapaService {

    private final GlpiClient glpi;
    private final MesaRepository repo;

    public MapaService(GlpiClient glpi, MesaRepository repo) {
        this.glpi = glpi;
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<MesaDto> listar() {
        glpi.exigirConfiguracao();
        return repo.findAll(Sort.by("glpiId")).stream()
                .map(m -> new MesaDto(m.getGlpiId(), m.getX(), m.getY()))
                .toList();
    }

    /** Substitui o mapa inteiro: computador fora da lista sai do mapa. */
    @Transactional
    public List<MesaDto> salvar(List<MesaDto> mesas) {
        glpi.exigirConfiguracao();
        Set<Integer> ids = new HashSet<>();
        for (MesaDto m : mesas) {
            if (!ids.add(m.glpiId())) {
                throw new IllegalArgumentException("Computador " + m.glpiId() + " aparece mais de uma vez no mapa");
            }
        }
        repo.deleteAllInBatch();
        repo.flush();
        repo.saveAll(mesas.stream().map(m -> new Mesa(m.glpiId(), m.x(), m.y())).toList());
        return mesas.stream()
                .sorted((a, b) -> Integer.compare(a.glpiId(), b.glpiId()))
                .toList();
    }
}
