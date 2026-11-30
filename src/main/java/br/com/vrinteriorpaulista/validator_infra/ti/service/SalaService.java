package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.dto.SalaDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.SalaResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Mesa;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Sala;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.SalaRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

/**
 * Salas da planta (ti.sala). A sala de um computador é calculada pela mesa: não há vínculo guardado, então apagar
 * uma sala deixa as mesas onde estão, só que "sem sala".
 */
@Service
public class SalaService {

    private final GlpiClient glpi;
    private final SalaRepository repo;

    public SalaService(GlpiClient glpi, SalaRepository repo) {
        this.glpi = glpi;
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public List<SalaDto> listar() {
        glpi.exigirConfiguracao();
        return repo.findAll(Sort.by("nome", "id")).stream().map(SalaService::dto).toList();
    }

    @Transactional(readOnly = true)
    public SalaDto buscar(long id) {
        glpi.exigirConfiguracao();
        return dto(carregar(id));
    }

    @Transactional
    public SalaDto criar(SalaDto dados) {
        glpi.exigirConfiguracao();
        Sala sala = new Sala();
        aplicar(sala, dados);
        return dto(repo.save(sala));
    }

    @Transactional
    public SalaDto atualizar(long id, SalaDto dados) {
        glpi.exigirConfiguracao();
        Sala sala = carregar(id);
        aplicar(sala, dados);
        return dto(sala);
    }

    @Transactional
    public void apagar(long id) {
        glpi.exigirConfiguracao();
        repo.delete(carregar(id));
    }

    /**
     * Sala cuja área contém a mesa (bordas incluídas). Se mais de uma contiver, vale a menor (sala dentro de sala);
     * empate, o menor id.
     */
    public static SalaResumo localizar(List<Sala> salas, Mesa mesa) {
        if (mesa == null) {
            return null;
        }
        return salas.stream()
                .filter(s -> s.contem(mesa.getX(), mesa.getY()))
                .min(Comparator.comparingDouble(Sala::area).thenComparing(Sala::getId))
                .map(s -> new SalaResumo(s.getId(), s.getNome(), s.getCor()))
                .orElse(null);
    }

    private Sala carregar(long id) {
        return repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Sala não encontrada"));
    }

    private static void aplicar(Sala sala, SalaDto dados) {
        if (dados.x() + dados.largura() > 100.0001 || dados.y() + dados.altura() > 100.0001) {
            throw new IllegalArgumentException("A sala passa da borda da planta (x + largura e y + altura até 100)");
        }
        sala.setNome(dados.nome().trim());
        sala.setX(dados.x());
        sala.setY(dados.y());
        sala.setLargura(dados.largura());
        sala.setAltura(dados.altura());
        sala.setCor(dados.cor() == null || dados.cor().isBlank() ? null : dados.cor().toUpperCase());
    }

    private static SalaDto dto(Sala s) {
        return new SalaDto(s.getId(), s.getNome(), s.getX(), s.getY(), s.getLargura(), s.getAltura(), s.getCor());
    }
}
