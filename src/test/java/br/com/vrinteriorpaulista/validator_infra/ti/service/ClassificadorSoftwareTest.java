package br.com.vrinteriorpaulista.validator_infra.ti.service;

import br.com.vrinteriorpaulista.validator_infra.ti.Fixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClassificadorSoftwareTest {

    private final ClassificadorSoftware padrao = new ClassificadorSoftware(Fixtures.gruposPadrao());

    @Test
    void gruposNaOrdemDaConfiguracaoComOutrosPorUltimo() {
        assertThat(padrao.nomesDosGrupos()).containsExactly("Office", "Navegadores", "Acesso remoto", "VR Software",
                "Desenvolvimento", "Banco de dados", "Segurança", "Drivers e componentes", "Outros");
    }

    @Test
    void grupoPeloNomeComOsPadroesDeProducao() {
        assertThat(padrao.grupo("Microsoft 365 Apps para Pequenos e Médios negócios - pt-br", "application")).isEqualTo("Office");
        assertThat(padrao.grupo("Google Chrome", null)).isEqualTo("Navegadores");
        assertThat(padrao.grupo("AnyDesk", null)).isEqualTo("Acesso remoto");
        assertThat(padrao.grupo("TightVNC", null)).isEqualTo("Acesso remoto");
        assertThat(padrao.grupo("VRMaster", null)).isEqualTo("VR Software");
        assertThat(padrao.grupo("VR Concentrador", null)).isEqualTo("VR Software");
        assertThat(padrao.grupo("pgAdmin 4", null)).isEqualTo("Banco de dados");
        assertThat(padrao.grupo("Docker Desktop", null)).isEqualTo("Desenvolvimento");
        assertThat(padrao.grupo("Kaspersky Endpoint Security", null)).isEqualTo("Segurança");
        assertThat(padrao.grupo("Realtek Audio Driver", null)).isEqualTo("Drivers e componentes");
        assertThat(padrao.grupo("WhatsApp", "store")).isEqualTo("Outros");
    }

    @Test
    void padraoCasaSoNoComecoDaPalavra() {
        // "VR" não casa dentro de "Driver", "Git" não casa dentro de "Digital"
        assertThat(padrao.grupo("Printer Driver", null)).isEqualTo("Drivers e componentes");
        assertThat(padrao.grupo("Digital Editions", null)).isEqualTo("Outros");
    }

    @Test
    void padraoMaisLongoGanha() {
        // "Microsoft Edge WebView2" (Drivers) é mais específico que "Microsoft Edge" (Navegadores)
        assertThat(padrao.grupo("Microsoft Edge WebView2 Runtime", null)).isEqualTo("Drivers e componentes");
        assertThat(padrao.grupo("Microsoft Edge", null)).isEqualTo("Navegadores");
        // "IntelliJ" ganha de "Intel"; "OpenVPN" ganha de "AMD" em "amd64"
        assertThat(padrao.grupo("IntelliJ IDEA Community Edition 2025.1", null)).isEqualTo("Desenvolvimento");
        assertThat(padrao.grupo("OpenVPN 2.5.7-I602 amd64", null)).isEqualTo("Segurança");
    }

    @Test
    void semAcentoESemMaiusculas() {
        ClassificadorSoftware c = new ClassificadorSoftware("Segurança=antivírus;Outro=X");
        assertThat(c.grupo("ANTIVIRUS Corporativo", null)).isEqualTo("Segurança");
    }

    @Test
    void componentesDoSistemaSemPadraoVaoParaDrivers() {
        assertThat(padrao.grupo("Microsoft.UI.Xaml.2.8", "system_component")).isEqualTo("Drivers e componentes");
        assertThat(padrao.grupo("KB5054156", "update")).isEqualTo("Drivers e componentes");
        // sem o grupo configurado, vão para Outros
        assertThat(new ClassificadorSoftware("Office=Office").grupo("KB5054156", "update")).isEqualTo("Outros");
    }

    @Test
    void nomeDoProgramaSemVersaoESemArquitetura() {
        assertThat(ClassificadorSoftware.nomePrograma("OpenVPN 2.5.7-I602 amd64")).isEqualTo("OpenVPN");
        assertThat(ClassificadorSoftware.nomePrograma("LibreOffice 25.2.3.2")).isEqualTo("LibreOffice");
        assertThat(ClassificadorSoftware.nomePrograma("Microsoft Visual C++ 2013 Redistributable (x64) - 12.0.40664"))
                .isEqualTo("Microsoft Visual C++ 2013 Redistributable");
        assertThat(ClassificadorSoftware.nomePrograma("Python 3.13.3 Add to Path (64-bit)")).isEqualTo("Python Add to Path");
        assertThat(ClassificadorSoftware.nomePrograma("Windows SDK Desktop Tools x64")).isEqualTo("Windows SDK Desktop Tools");
        // número solto fica: é parte do nome
        assertThat(ClassificadorSoftware.nomePrograma("PostgreSQL 14")).isEqualTo("PostgreSQL 14");
        assertThat(ClassificadorSoftware.nomePrograma("AnyDesk")).isEqualTo("AnyDesk");
    }

    @Test
    void chaveJuntaOMesmoPrograma() {
        assertThat(ClassificadorSoftware.chavePrograma("AnyDesk 8.0.6"))
                .isEqualTo(ClassificadorSoftware.chavePrograma("ANYDESK (x64)"))
                .isEqualTo("anydesk");
        assertThat(ClassificadorSoftware.chavePrograma("Notepad++ 8.6 (64-bit x64)")).isEqualTo("notepad++");
    }

    @Test
    void versoesComparadasPorParteNumerica() {
        List<String> versoes = new ArrayList<>(List.of("9.0.4", "10.0.1", "8.1.0", "9.0.10", "9.0"));
        versoes.sort(ClassificadorSoftware.VERSOES.reversed());

        assertThat(versoes).containsExactly("10.0.1", "9.0.10", "9.0.4", "9.0", "8.1.0");
        assertThat(ClassificadorSoftware.compararVersoes("158.0.8127.37", "158.0.8127.37")).isZero();
        assertThat(ClassificadorSoftware.compararVersoes("1.0.1", "1.0.beta")).isPositive();
        assertThat(ClassificadorSoftware.compararVersoes(null, "1.0")).isNegative();
    }
}
