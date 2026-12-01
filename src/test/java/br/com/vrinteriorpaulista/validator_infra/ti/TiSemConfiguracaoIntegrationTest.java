package br.com.vrinteriorpaulista.validator_infra.ti;

import br.com.vrinteriorpaulista.validator_infra.config.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GlpiClient real, sem GLPI_URL/tokens (application-test.properties): o módulo fica desligado e o resto do portal
 * segue normal.
 */
@IntegrationTest
class TiSemConfiguracaoIntegrationTest {

    private static final String MENSAGEM = "Integração com o GLPI não configurada";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void todosOsEndpointsRespondem503() throws Exception {
        String admin = token();

        for (String caminho : new String[]{"/api/ti/equipamentos", "/api/ti/equipamentos/1", "/api/ti/alertas",
                "/api/ti/softwares?busca=anydesk", "/api/ti/softwares/visao-geral", "/api/ti/resumo", "/api/ti/estados",
                "/api/ti/fornecedores", "/api/ti/equipamentos/1/alteracoes", "/api/ti/salas", "/api/ti/salas/1",
                "/api/ti/departamentos", "/api/ti/colaboradores", "/api/ti/colaboradores/1",
                "/api/ti/mapa", "/api/ti/perifericos", "/api/ti/patrimonio", "/api/ti/etiquetas.pdf?todos=true",
                "/api/ti/etiquetas.pdf?itens=computador:1", "/api/ti/itens/computador/1/termo.pdf"}) {
            mockMvc.perform(get(caminho).header(HttpHeaders.AUTHORIZATION, admin))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.mensagem").value(MENSAGEM));
        }
        mockMvc.perform(put("/api/ti/mapa").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("[{\"glpiId\":1,\"x\":1,\"y\":2}]"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensagem").value(MENSAGEM));
        mockMvc.perform(put("/api/ti/equipamentos/1/patrimonio").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"patrimonio\":\"1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensagem").value(MENSAGEM));
        mockMvc.perform(post("/api/ti/salas").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"A\",\"x\":0,\"y\":0,\"largura\":10,\"altura\":10}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensagem").value(MENSAGEM));
    }

    @Test
    void restoDoPortalSegueNormal() throws Exception {
        mockMvc.perform(get("/api/usuarios").header(HttpHeaders.AUTHORIZATION, token()))
                .andExpect(status().isOk());
    }

    private String token() throws Exception {
        String resposta = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"admin\",\"senha\":\"admin\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(resposta, "$.token");
    }
}
