package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import br.com.vrinteriorpaulista.validator_infra.ti.service.ClassificadorSoftware;
import br.com.vrinteriorpaulista.validator_infra.ti.service.MapeadorGlpi;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.List;
import java.util.Properties;

/**
 * Amostras do GLPI 11 em src/test/resources/glpi. computadores.json e ficha.json são respostas reais com série,
 * MAC, nome, contato, UUID, seriais e IPs trocados por valores fictícios. sistema-operacional.json
 * (Computer/1/Item_OperatingSystem) e antivirus.json (Computer/1/ItemAntivirus) também são reais, com nome, dono e
 * chave do Windows trocados. sistemas-lote.json é a chamada global Item_OperatingSystem real (1 linha), mais um
 * computador 2 e uma linha excluída sintéticos para testar a junção por id. logs.json segue a estrutura
 * real de with_logs do GLPI 11 (objeto indexado por id, com o ruído do inventário), com valores fictícios.
 * firmwares.json (DeviceFirmware) e o monitor de fichaComHistorico são sintéticos: o notebook da amostra veio com
 * _connections vazio.
 */
public final class Fixtures {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Fixtures() {
    }

    public static String texto(String nome) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/glpi/" + nome)) {
            if (in == null) throw new IllegalArgumentException("Fixture não encontrada: " + nome);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode json(String nome) {
        return JSON.readTree(texto(nome));
    }

    public static JsonNode computadores() {
        return json("computadores.json");
    }

    public static JsonNode sistemasLote() {
        return json("sistemas-lote.json");
    }

    public static JsonNode firmwares() {
        return json("firmwares.json");
    }

    /** Ficha real com o histórico (with_logs) e um monitor sintético conectado (with_connections). */
    public static FichaGlpi fichaComHistorico() {
        FichaGlpi ficha = ficha();
        tools.jackson.databind.node.ObjectNode c = (tools.jackson.databind.node.ObjectNode) ficha.computador();
        c.set("_logs", json("logs.json"));
        c.set("_connections", JSON.readTree(
                "{\"Monitor\":[{\"id\":3,\"name\":\"DELL P2419H\",\"serial\":\"MON-TESTE-001\",\"size\":\"23.80\","
                        + "\"manufacturers_id\":2,\"is_deleted\":0}]}"));
        return ficha;
    }

    /** app.ti.softwares-grupos como vai para produção (lido do application.properties). */
    public static String gruposPadrao() {
        try (InputStream in = Fixtures.class.getResourceAsStream("/application.properties")) {
            Properties p = new Properties();
            p.load(in);
            return p.getProperty("app.ti.softwares-grupos");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static MapeadorGlpi mapeador() {
        return new MapeadorGlpi(ZoneId.of("UTC"), ZoneId.of("America/Sao_Paulo"), List.of("system"),
                new ClassificadorSoftware(gruposPadrao()));
    }

    public static FichaGlpi ficha() {
        return new FichaGlpi(json("ficha.json"), json("sistema-operacional.json"), json("antivirus.json"));
    }
}
