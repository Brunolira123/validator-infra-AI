package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import br.com.vrinteriorpaulista.validator_infra.ti.dto.TipoItem;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorItens.ItemGlpi;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TipoComputadorTest {

    private final TipoComputador padrao = TipoComputador.padrao();

    @Test
    void tiposDaDockViramNotebookComOOriginalVisivel() {
        assertThat(padrao.tipo("Docking Station")).isEqualTo(new TipoComputador.Tipo("Notebook", "Docking Station"));
        assertThat(padrao.tipo("Port Replicator")).isEqualTo(new TipoComputador.Tipo("Notebook", "Port Replicator"));
        assertThat(padrao.tipo("Expansion Chassis")).isEqualTo(new TipoComputador.Tipo("Notebook", "Expansion Chassis"));
        // sem diferenciar maiúsculas e espaços
        assertThat(padrao.tipo(" docking  station ")).isEqualTo(new TipoComputador.Tipo("Notebook", "docking  station"));
    }

    @Test
    void outrosTiposFicamComoVieramSemTipoOriginal() {
        assertThat(padrao.tipo("Notebook")).isEqualTo(new TipoComputador.Tipo("Notebook", null));
        assertThat(padrao.tipo("Desktop")).isEqualTo(new TipoComputador.Tipo("Desktop", null));
        assertThat(padrao.tipo("Mini Tower")).isEqualTo(new TipoComputador.Tipo("Mini Tower", null));
        assertThat(padrao.tipo(null)).isEqualTo(new TipoComputador.Tipo(null, null));
    }

    @Test
    void listaVemDaConfiguracao() {
        TipoComputador configurado = new TipoComputador(List.of("Docking Station", " Estação de acoplamento ", ""));

        assertThat(configurado.tipo("Estacao de Acoplamento").tipo()).isEqualTo("Notebook");
        assertThat(configurado.tipo("Port Replicator")).isEqualTo(new TipoComputador.Tipo("Port Replicator", null));
    }

    @Test
    void naListaENaFichaDoComputador() {
        ObjectNode pc = (ObjectNode) Fixtures.computadores().get(0).deepCopy();
        pc.put("computertypes_id", "Docking Station");
        MapeadorGlpi mapeador = new MapeadorGlpi(ZoneId.of("UTC"), ZoneId.of("America/Sao_Paulo"), List.of("system"),
                new ClassificadorSoftware(""), padrao);

        EquipamentoGlpi e = mapeador.mapear(pc, null);

        assertThat(e.tipo()).isEqualTo("Notebook");
        assertThat(e.tipoOriginal()).isEqualTo("Docking Station");
        assertThat(Fixtures.mapeador().mapear(Fixtures.computadores().get(0), null))
                .extracting(EquipamentoGlpi::tipo, EquipamentoGlpi::tipoOriginal).containsExactly("Notebook", null);
    }

    @Test
    void noPatrimonioSoOComputadorETrocado() {
        ObjectNode pc = (ObjectNode) Fixtures.computadores().get(0).deepCopy();
        pc.put("computertypes_id", "Port Replicator");
        ClassificadorPeriferico classificador = new ClassificadorPeriferico(List.of(), List.of());

        ItemGlpi item = MapeadorItens.item(TipoItem.COMPUTADOR, pc, classificador, padrao);

        assertThat(item.tipo()).isEqualTo("Notebook");
        assertThat(item.tipoOriginal()).isEqualTo("Port Replicator");
        assertThat(item.telaDoNotebook().tipoOriginal()).isEqualTo("Port Replicator");
        assertThat(MapeadorItens.item(TipoItem.MONITOR, Fixtures.json("monitores.json").get(0), classificador, padrao)
                .tipoOriginal()).isNull();
    }
}
