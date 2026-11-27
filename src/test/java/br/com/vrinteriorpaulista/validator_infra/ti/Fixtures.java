package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.ti.glpi.FichaGlpi;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Amostras do GLPI 11 em src/test/resources/glpi. computadores.json e ficha.json são respostas reais com série,
 * MAC, nome, contato, UUID, seriais e IPs trocados por valores fictícios. sistema-operacional.json
 * (Computer/1/Item_OperatingSystem) e antivirus.json (Computer/1/ItemAntivirus) também são reais, com nome, dono e
 * chave do Windows trocados. sistemas-lote.json é a chamada global Item_OperatingSystem real (1 linha), mais um
 * computador 2 e uma linha excluída sintéticos para testar a junção por id.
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

    public static FichaGlpi ficha() {
        return new FichaGlpi(json("ficha.json"), json("sistema-operacional.json"), json("antivirus.json"));
    }
}
