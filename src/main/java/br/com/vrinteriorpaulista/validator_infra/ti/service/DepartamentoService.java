package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.service.UsuarioLogadoService;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoDto;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.DepartamentoResumo;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Alteracao;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.Departamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ItemDepartamento;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ParametroTi;
import br.com.vrinteriorpaulista.validator_infra.ti.entity.ResponsavelId;
import br.com.vrinteriorpaulista.validator_infra.ti.glpi.GlpiClient;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.AlteracaoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ColaboradorRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.DepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ItemDepartamentoRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.repository.ParametroTiRepository;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ParqueService.Bem;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Departamentos (ti.departamento, a antiga ti.sala) e o departamento definido no próprio item (ti.item_departamento).
 * Na primeira subida sem nenhum departamento, cria Suporte, Implantação, Comercial, Diretoria e Estagiários numa
 * grade de 3 em cima e 2 embaixo que ocupa a planta toda; o marco fica em ti.parametro, para não recriar se forem
 * apagados depois.
 */
@Slf4j
@Service
public class DepartamentoService {

    /** nome, cor; os 3 primeiros na linha de cima, os 2 últimos na de baixo. */
    static final List<String[]> PADRAO = List.of(
            new String[]{"Suporte", "#F97316"},
            new String[]{"Implantação", "#8B5CF6"},
            new String[]{"Comercial", "#0EA5E9"},
            new String[]{"Diretoria", "#10B981"},
            new String[]{"Estagiários", "#EAB308"});

    private final GlpiClient glpi;
    private final DepartamentoRepository repo;
    private final ColaboradorRepository colaboradores;
    private final ItemDepartamentoRepository itens;
    private final ParametroTiRepository parametros;
    private final AlteracaoRepository alteracoes;
    private final ParqueService parque;
    private final UsuarioLogadoService usuarioLogado;
    private final TransactionTemplate transacao;
    private final Clock clock = Clock.systemUTC();

    public DepartamentoService(GlpiClient glpi, DepartamentoRepository repo, ColaboradorRepository colaboradores,
                               ItemDepartamentoRepository itens, ParametroTiRepository parametros,
                               AlteracaoRepository alteracoes, ParqueService parque, UsuarioLogadoService usuarioLogado,
                               PlatformTransactionManager transacoes) {
        this.glpi = glpi;
        this.repo = repo;
        this.colaboradores = colaboradores;
        this.itens = itens;
        this.parametros = parametros;
        this.alteracoes = alteracoes;
        this.parque = parque;
        this.usuarioLogado = usuarioLogado;
        this.transacao = new TransactionTemplate(transacoes);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void aoSubir() {
        try {
            criarPadroes();
        } catch (RuntimeException e) {
            log.warn("TI: não foi possível criar os departamentos padrão: {}", e.getMessage());
        }
    }

    /**
     * Cria os departamentos padrão uma vez só: sem o marco e sem nenhum departamento, cria; com departamentos (ex.: as
     * salas da 1.13), só registra o marco.
     *
     * @return quantos foram criados
     */
    public int criarPadroes() {
        Integer criados = transacao.execute(s -> {
            if (parametros.existsById(ParametroTi.DEPARTAMENTOS_PADRAO)) {
                return 0;
            }
            int n = 0;
            if (repo.count() == 0) {
                double terco = 100.0 / 3;
                for (int i = 0; i < PADRAO.size(); i++) {
                    boolean cima = i < 3;
                    double largura = cima ? terco : 50.0;
                    double x = cima ? i * terco : (i - 3) * 50.0;
                    repo.save(new Departamento(PADRAO.get(i)[0], x, cima ? 0 : 50, largura, 50, PADRAO.get(i)[1]));
                    n++;
                }
                log.info("TI 1.14: {} departamentos padrão criados", n);
            }
            parametros.save(new ParametroTi(ParametroTi.DEPARTAMENTOS_PADRAO, n > 0 ? "criados" : "já havia departamentos",
                    clock.instant()));
            return n;
        });
        return criados == null ? 0 : criados;
    }

    @Transactional(readOnly = true)
    public List<DepartamentoDto> listar() {
        glpi.exigirConfiguracao();
        return repo.findAll(Sort.by("nome", "id")).stream().map(DepartamentoService::dto).toList();
    }

    @Transactional(readOnly = true)
    public DepartamentoDto buscar(long id) {
        glpi.exigirConfiguracao();
        return dto(carregar(id));
    }

    @Transactional
    public DepartamentoDto criar(DepartamentoDto dados) {
        glpi.exigirConfiguracao();
        Departamento d = new Departamento();
        aplicar(d, dados);
        return dto(repo.save(d));
    }

    @Transactional
    public DepartamentoDto atualizar(long id, DepartamentoDto dados) {
        glpi.exigirConfiguracao();
        Departamento d = carregar(id);
        aplicar(d, dados);
        return dto(d);
    }

    /** Os colaboradores dele ficam sem departamento; o departamento definido nos itens é apagado. */
    @Transactional
    public void apagar(long id) {
        glpi.exigirConfiguracao();
        Departamento d = carregar(id);
        colaboradores.tirarDoDepartamento(id);
        itens.apagarDoDepartamento(id);
        repo.delete(d);
    }

    // ---- Departamento do item ----

    /**
     * PUT /api/ti/itens/{tipo}/{id}/departamento. Só para item sem responsável: com responsável (com departamento),
     * 409; periférico ligado a um computador segue o computador, 409 também.
     *
     * @param corpo { "departamentoId": 3 } ou { "departamentoId": null } para tirar
     */
    public DepartamentoResumo definirNoItem(TipoItem tipo, int id, JsonNode corpo) {
        glpi.exigirConfiguracao();
        Long departamentoId = lerDepartamentoId(corpo);
        Bem bem = parque.carregar().bem(tipo, id); // 404 se não existe no GLPI
        if (bem.proprio() != null && bem.proprio().colaborador() != null
                && bem.proprio().colaborador().getDepartamentoId() != null) {
            throw new IllegalStateException("O departamento vem do colaborador " + bem.proprio().nome()
                    + "; mude no cadastro dele");
        }
        if (tipo != TipoItem.COMPUTADOR && bem.computador() != null) {
            String pc = bem.computador().nome() != null ? bem.computador().nome() : "#" + bem.computador().id();
            throw new IllegalStateException("O departamento vem do computador " + pc + ", ao qual o item está ligado");
        }
        Departamento novo = departamentoId == null ? null : carregar(departamentoId);
        ResponsavelId chave = new ResponsavelId(tipo.itemtype(), id);
        String login = usuarioLogado.atual().login();
        transacao.executeWithoutResult(s -> {
            ItemDepartamento atual = itens.findById(chave).orElse(null);
            Long de = atual != null ? atual.getDepartamentoId() : null;
            if (Objects.equals(de, departamentoId)) {
                return;
            }
            String deNome = de == null ? null : repo.findById(de).map(Departamento::getNome).orElse("#" + de);
            if (novo == null) {
                itens.delete(atual);
            } else {
                itens.save(new ItemDepartamento(tipo.itemtype(), id, novo.getId()));
            }
            alteracoes.save(new Alteracao(tipo.itemtype(), id, "departamento", deNome, novo == null ? null : novo.getNome(),
                    login, Instant.now()));
        });
        return novo == null ? null : new DepartamentoResumo(novo.getId(), novo.getNome(), novo.getCor(),
                DepartamentoResumo.Origem.ITEM);
    }

    private static Long lerDepartamentoId(JsonNode corpo) {
        if (corpo == null || !corpo.isObject() || !corpo.has("departamentoId")) {
            throw new IllegalArgumentException("Envie { \"departamentoId\": id } ou { \"departamentoId\": null }");
        }
        for (String campo : corpo.propertyNames()) {
            if (!campo.equals("departamentoId")) throw new IllegalArgumentException("Campo desconhecido: " + campo);
        }
        JsonNode v = corpo.get("departamentoId");
        if (v.isNull()) return null;
        if (!v.isIntegralNumber() || v.asLong() <= 0) {
            throw new IllegalArgumentException("departamentoId deve ser um id de departamento ou null");
        }
        return v.asLong();
    }

    Departamento carregar(long id) {
        return repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Departamento não encontrado"));
    }

    private static void aplicar(Departamento d, DepartamentoDto dados) {
        if (dados.x() + dados.largura() > 100.0001 || dados.y() + dados.altura() > 100.0001) {
            throw new IllegalArgumentException("O departamento passa da borda da planta (x + largura e y + altura até 100)");
        }
        d.setNome(dados.nome().trim());
        d.setX(dados.x());
        d.setY(dados.y());
        d.setLargura(dados.largura());
        d.setAltura(dados.altura());
        d.setCor(dados.cor() == null || dados.cor().isBlank() ? null : dados.cor().toUpperCase());
    }

    static DepartamentoDto dto(Departamento d) {
        return new DepartamentoDto(d.getId(), d.getNome(), d.getX(), d.getY(), d.getLargura(), d.getAltura(), d.getCor());
    }
}
