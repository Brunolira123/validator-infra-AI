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
        assertThat(padrao.nomesDosGrupos()).containsExactly("VR Software", "Office", "Navegadores", "Acesso remoto",
                "Banco de dados", "Segurança", "Desenvolvimento", "Drivers", "Componentes", "Outros");
        // os que aparecem na ficha e na contagem, nessa ordem
        assertThat(padrao.gruposQueImportam()).containsExactly("VR Software", "Office", "Navegadores", "Acesso remoto",
                "Banco de dados", "Segurança", "Desenvolvimento");
        assertThat(ClassificadorSoftware.importa("Drivers")).isFalse();
        assertThat(ClassificadorSoftware.importa("Componentes")).isFalse();
        assertThat(ClassificadorSoftware.importa("Outros")).isTrue();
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
        assertThat(padrao.grupo("Realtek Audio Driver", null)).isEqualTo("Drivers");
        assertThat(padrao.grupo("WhatsApp", "store")).isEqualTo("Outros");
    }

    @Test
    void padraoCasaSoNoComecoDaPalavra() {
        // "VR" não casa dentro de "Driver", "Git" não casa dentro de "Digital"
        assertThat(padrao.grupo("Printer Driver", null)).isEqualTo("Componentes");
        assertThat(padrao.grupo("Digital Editions", null)).isEqualTo("Outros");
    }

    @Test
    void padraoMaisLongoGanha() {
        // "Microsoft Edge WebView" (Componentes) é mais específico que "Microsoft Edge" (Navegadores)
        assertThat(padrao.grupo("Microsoft Edge WebView2 Runtime", null)).isEqualTo("Componentes");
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
    void componentesDoSistemaVaoParaComponentes() {
        assertThat(padrao.grupo("Microsoft.UI.Xaml.2.8", "system_component")).isEqualTo("Componentes");
        assertThat(padrao.grupo("KB5054156", "update")).isEqualTo("Componentes");
        // categoria de sistema vence o nome: o interpretador do Python é componente, o instalador avulso não
        assertThat(padrao.grupo("Python 3.13.3 Core Interpreter (64-bit)", "system_component")).isEqualTo("Componentes");
        assertThat(padrao.grupo("Python 3.13.3 (64-bit)", "application")).isEqualTo("Desenvolvimento");
        // sem o grupo configurado, vão para Outros
        assertThat(new ClassificadorSoftware("Office=Office").grupo("KB5054156", "update")).isEqualTo("Outros");
    }

    @Test
    void runtimesERedistribuiveisSaoComponentesComOsNomesDaAmostra() {
        for (String nome : new String[]{
                "Microsoft Visual C++ 2013 Redistributable (x64) - 12.0.40664",
                "Microsoft Visual C++ v14 Redistributable (x86) - 14.50.35719",
                "Microsoft Visual C++ 2015 UWP Desktop Runtime Package",
                "Microsoft Windows Desktop Runtime 10.0.11 (x64)",
                "Microsoft ASP.NET Core 7.0.7 - Shared Framework (x64)",
                "Microsoft .Net Native Framework Package 1.7",
                "Windows Software Development Kit - Windows 10.0.26100.3916",
                "Windows SDK AddOn",
                "Java 8 Update 111 (64-bit)",
                "Update for x64-based Windows Systems (KB5001716)",
                "Update for (KB2504637)",
                "Microsoft Edge Update",
                "Microsoft Update Health Tools",
                "Microsoft Visual Studio Installer",
                "Ferramentas de Build do Visual Studio 2019",
                "MSI to redistribute MS VS2010 CRT libraries",
                "Microsoft System CLR Types para SQL Server 2019",
                "Microsoft Windows Application Compatibility Fix Database",
                "Parsec Virtual Display Driver",
                "WindowsAppRuntime.1.8",
                "vs_CoreEditorFonts",
                "Microsoft UI Xaml 2.8",
                "DirectX End-User Runtime",
                "Microsoft Office Click-to-Run Extensibility Component",
                "Intel(R) Management Engine Firmware"}) {
            assertThat(padrao.grupo(nome, "application")).as(nome).isEqualTo("Componentes");
        }
    }

    @Test
    void desenvolvimentoSoComAsFerramentasDeVerdade() {
        for (String nome : new String[]{
                "IntelliJ IDEA Community Edition 2025.1.1.1",
                "Visual Studio Code",
                "Visual Studio Community 2022",
                "Git",
                "Docker Desktop",
                "Node.js",
                "Python Launcher",
                "Java(TM) SE Development Kit 17.0.12 (64-bit)",
                "Java SE Development Kit 8 Update 111 (64-bit)",
                "Postman x64 11.40.4",
                "Android Studio"}) {
            assertThat(padrao.grupo(nome, "application")).as(nome).isEqualTo("Desenvolvimento");
        }
        // fora da lista: ficam em Outros
        assertThat(padrao.grupo("Go Programming Language amd64 go1.26.5", "application")).isEqualTo("Outros");
        assertThat(padrao.grupo("NetBeans IDE 8.2", "application")).isEqualTo("Outros");
        assertThat(padrao.grupo("PuTTY release 0.83 (64-bit)", "application")).isEqualTo("Outros");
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
