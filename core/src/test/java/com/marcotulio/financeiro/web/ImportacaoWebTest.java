package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.marcotulio.financeiro.TesteDeIntegracao;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cadastro.ServicoUsuarios;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import jakarta.servlet.MultipartConfigElement;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/**
 * Tela de importação da planilha (RF11): envio, prévia e gravação, com controle de acesso e CSRF.
 * As planilhas são sintéticas, geradas no próprio teste.
 *
 * <p>A importação grava numa transação só; o {@code @AfterEach} apaga o que foi gravado (só no
 * teste: a aplicação nunca exclui).
 */
class ImportacaoWebTest extends TesteDeIntegracao {

    private static final String LOGIN = "marco";
    private static final String TIPO_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String SENHA = "senha-de-teste";
    private static final Pattern TOKEN_CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern ID_DO_ENVIO = Pattern.compile("name=\"envio\" value=\"([^\"]+)\"");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ServicoCategorias categorias;

    @Autowired
    private ServicoDestinatarios destinatarios;

    @Autowired
    private ServicoUsuarios usuarios;

    @Autowired
    private MultipartConfigElement configuracaoDoEnvio;

    @Autowired
    private GravacaoDaImportacao gravacao;

    @LocalServerPort
    private int porta;

    @Autowired
    private JdbcClient jdbc;

    private long alimentacao;
    private long moto;
    private long salario;
    private long marco;
    private long casa;

    @BeforeEach
    void cadastraOQueAImportacaoUsa() {
        alimentacao = categorias.cadastrarSeAusente("Alimentação de teste", TipoCategoria.DESPESA, true).id();
        moto = categorias.cadastrarSeAusente("Moto de teste", TipoCategoria.DESPESA, true).id();
        salario = categorias.cadastrarSeAusente("Salário de teste", TipoCategoria.RECEITA, true).id();
        marco = destinatarios.cadastrarSeAusente("Marco", "@mt").id();
        destinatarios.cadastrarSeAusente("Ana", "@ana");
        casa = destinatarios.cadastrarSeAusente("Casa", "@casa").id();
    }

    @AfterEach
    void apagaOQueOTesteGravou() {
        jdbc.sql("DELETE FROM lancamento").update();
        jdbc.sql("DELETE FROM ajuste_reserva").update();
        jdbc.sql("DELETE FROM usuario WHERE login = 'marco'").update();
        jdbc.sql("DELETE FROM destinatario WHERE marcacao_bot IN ('@mt', '@ana', '@casa')").update();
        jdbc.sql("DELETE FROM categoria WHERE nome IN ('Alimentação de teste', 'Moto de teste', 'Salário de teste')")
                .update();
    }

    // ----- controle de acesso, CSRF e envio -----

    @Test
    void telaDeEnvioExigeLogin() throws Exception {
        // Act e Assert
        mvc.perform(get("/importacao")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void telaDeEnvioTrazOCampoDeArquivosEOTokenCsrf() throws Exception {
        // Act e Assert
        mvc.perform(get("/importacao").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("enctype=\"multipart/form-data\"")))
                .andExpect(content().string(containsString("name=\"arquivos\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void recusaOEnvioSemTokenCsrf() throws Exception {
        // Act e Assert
        mvc.perform(multipart("/importacao").file(outubro()).with(user(LOGIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    void envioSemArquivoPedeUmArquivo() throws Exception {
        // Arrange: o navegador manda uma parte vazia quando nenhum arquivo é escolhido
        MockMultipartFile nenhum = new MockMultipartFile("arquivos", "", TIPO_XLSX, new byte[0]);

        // Act e Assert
        mvc.perform(multipart("/importacao").file(nenhum).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Escolha ao menos um arquivo .xlsx.")));
    }

    @Test
    void arquivoQueNaoEhPlanilhaVoltaParaOEnvioComAMensagem() throws Exception {
        // Arrange
        MockMultipartFile texto = new MockMultipartFile(
                "arquivos", "notas.xlsx", TIPO_XLSX, "não é planilha".getBytes(StandardCharsets.UTF_8));

        // Act e Assert
        mvc.perform(multipart("/importacao").file(texto).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("O arquivo notas.xlsx não é uma planilha .xlsx válida.")));
    }

    /**
     * No envio de arquivos, o token CSRF vai no corpo "multipart", junto com os arquivos. O filtro
     * do Spring Security o lê antes de a requisição chegar ao controlador. O MockMvc não prova que
     * isso funciona ({@code csrf()} põe o token pronto), então este teste usa o servidor de
     * verdade, como o navegador: entra, pega o token da página e envia o formulário.
     */
    @Test
    void envioPeloNavegadorComOTokenNoCorpoMultipartEhAceito() throws Exception {
        // Arrange
        try (HttpClient navegador = entrarPeloNavegador()) {
            // Act
            HttpResponse<String> envio = enviarPeloNavegador(navegador, outubro().getBytes());

            // Assert
            assertThat(envio.statusCode()).isEqualTo(302);
            assertThat(envio.headers().firstValue("Location")).hasValueSatisfying(
                    destino -> assertThat(destino).endsWith("/importacao/previa"));
        }
    }

    /**
     * Cada linha da prévia manda um campo ("paraQuemDaLinha-57"), e o Tomcat recusa com 400 um
     * formulário com mais campos que o limite {@code server.tomcat.max-parameter-count}. O
     * MockMvc não passa pelo Tomcat, por isso o teste usa o servidor de verdade.
     */
    @Test
    void previaComMaisDeMilLinhasEhImportadaPeloNavegador() throws Exception {
        // Arrange: 1.500 linhas, bem acima dos 1.000 campos que o Tomcat aceita por padrão
        int quantidade = 1500;
        PlanilhaSintetica planilha = new PlanilhaSintetica();
        for (int linha = 0; linha < quantidade; linha++) {
            planilha.despesa(LocalDate.of(2026, 10, 1 + linha % 28), "1.00", "Compra " + linha, "Alimentação");
        }
        try (HttpClient navegador = entrarPeloNavegador()) {
            assertThat(enviarPeloNavegador(navegador, planilha.emBytes()).statusCode()).isEqualTo(302);
            String pagina = paginaPeloNavegador(navegador, "/importacao/previa");
            StringBuilder formulario = new StringBuilder()
                    .append("_csrf=").append(URLEncoder.encode(campo(TOKEN_CSRF, pagina), StandardCharsets.UTF_8))
                    .append("&envio=").append(campo(ID_DO_ENVIO, pagina))
                    .append("&acao=importar&mes-0=2026-10")
                    .append("&categoria-0=").append(alimentacao)
                    .append("&paraQuemDoGrupo-0=").append(casa);
            for (int linha = 0; linha < quantidade; linha++) {
                formulario.append("&paraQuemDaLinha-").append(linha).append('=');
            }

            // Act
            HttpResponse<String> importacao = navegador.send(HttpRequest.newBuilder(endereco("/importacao/previa"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString(formulario.toString()))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            // Assert
            assertThat(importacao.statusCode()).isEqualTo(302);
            assertThat(importacao.headers().firstValue("Location")).hasValueSatisfying(
                    destino -> assertThat(destino).endsWith("/lancamentos?mes=2026-10"));
            assertThat(contarLancamentos()).isEqualTo(quantidade);
        }
    }

    // ----- limites do envio -----

    private static final String MENSAGEM_DO_LIMITE = "O envio passou do limite: no máximo 48 arquivos de uma vez,"
            + " cada um com até 5MB, e 40MB ao todo. Envie os meses em partes, do mais antigo para o mais recente.";

    @Test
    void mensagemDoLimiteCombinaComAConfiguracaoDoServidor() {
        // Act e Assert: a mensagem repete os números do application.yaml
        assertThat(configuracaoDoEnvio.getMaxFileSize()).isEqualTo(5L * 1024 * 1024);
        assertThat(configuracaoDoEnvio.getMaxRequestSize()).isEqualTo(40L * 1024 * 1024);
        assertThat(ControladorImportacao.MENSAGEM_DO_LIMITE).isEqualTo(MENSAGEM_DO_LIMITE);
    }

    @Test
    void maisArquivosQueOLimiteDaAplicacaoMostraOLimite() throws Exception {
        // Arrange: 49 arquivos cabem nas partes do Tomcat (49 + o token = 50), mas passam do limite
        MockMultipartHttpServletRequestBuilder envio = multipart("/importacao");
        for (int arquivo = 1; arquivo <= 49; arquivo++) {
            envio.file(new MockMultipartFile("arquivos", "mes-" + arquivo + ".xlsx", TIPO_XLSX, new byte[] {1}));
        }

        // Act e Assert
        mvc.perform(envio.with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(MENSAGEM_DO_LIMITE)));
    }

    /**
     * Acima do limite de partes ({@code server.tomcat.max-part-count}), o Tomcat recusa o corpo
     * inteiro, e nem o token CSRF é lido: sem o tratamento, o navegador recebia 413. O MockMvc não
     * passa pelo Tomcat, por isso os testes de limite usam o servidor de verdade.
     */
    @Test
    void arquivosAlemDoLimiteDePartesDoServidorVoltamParaOEnvioComOLimite() throws Exception {
        // Arrange
        byte[][] arquivos = new byte[60][];
        for (int arquivo = 0; arquivo < arquivos.length; arquivo++) {
            arquivos[arquivo] = new byte[] {1};
        }

        // Act e Assert
        conferirQueVoltaParaOEnvioComOLimite(arquivos);
    }

    /** Acima do tamanho por arquivo, o token CSRF também se perde: sem o tratamento, o navegador recebia 403. */
    @Test
    void arquivoMaiorQueOLimiteVoltaParaOEnvioComOLimite() throws Exception {
        // Act e Assert
        conferirQueVoltaParaOEnvioComOLimite(new byte[5 * 1024 * 1024 + 1]);
    }

    @Test
    void envioMaiorQueOLimiteTotalVoltaParaOEnvioComOLimite() throws Exception {
        // Arrange: 9 arquivos de 4,5MB, cada um dentro do limite, mas 40,5MB ao todo
        byte[][] arquivos = new byte[9][];
        for (int arquivo = 0; arquivo < arquivos.length; arquivo++) {
            arquivos[arquivo] = new byte[4608 * 1024];
        }

        // Act e Assert
        conferirQueVoltaParaOEnvioComOLimite(arquivos);
    }

    /**
     * O servidor só grava num arquivo temporário a parte enviada que passa do limite
     * {@code file-size-threshold}. Com o limite igual ao tamanho máximo aceito, a planilha fica
     * sempre em memória (RF11: o arquivo nunca é gravado no disco).
     */
    @Test
    void arquivoEnviadoNuncaVaiParaODisco() {
        // Act e Assert
        assertThat((long) configuracaoDoEnvio.getFileSizeThreshold())
                .isGreaterThanOrEqualTo(configuracaoDoEnvio.getMaxFileSize());
        assertThat(configuracaoDoEnvio.getMaxFileSize()).isPositive();
    }

    // ----- prévia -----

    @Test
    void envioLevaParaAPreviaComAsSugestoesEAsPendencias() throws Exception {
        // Arrange
        MockHttpSession sessao = new MockHttpSession();

        // Act
        mvc.perform(multipart("/importacao").file(outubro()).session(sessao).with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/importacao/previa"));
        String pagina = mvc.perform(get("/importacao/previa").session(sessao).with(user(LOGIN)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Assert
        assertThat(pagina)
                .contains("outubro.xlsx")
                .contains("value=\"2026-10\"")
                .contains("Escolha a categoria do sistema para &quot;Alimentação&quot; (despesa).")
                .contains("Parece uma parcela")
                .contains("1.500,00")
                .contains("name=\"_csrf\"")
                .contains("name=\"envio\" value=\"" + envio(sessao) + "\"");
        // "Moto MT" → Marco já vem escolhido na linha; o lote nunca vem pré-selecionado (RF13).
        assertThat(pagina).containsPattern(
                "name=\"paraQuemDaLinha-1\">\\s*<option value=\"\">[^<]*</option>\\s*"
                        + "(<option value=\"\\d+\">[^<]*</option>\\s*)*"
                        + "<option value=\"" + marco + "\"\\s+selected=\"selected\">Marco</option>");
        // (?s): o ponto também casa a quebra de linha; (?!</select>) para no fim de cada campo.
        assertThat(pagina).doesNotContainPattern("(?s)name=\"paraQuemDoGrupo-\\d+\">((?!</select>).)*selected");
    }

    @Test
    void previaSemArquivoEnviadoVoltaParaOEnvio() throws Exception {
        // Act e Assert
        mvc.perform(get("/importacao/previa").with(user(LOGIN))).andExpect(redirectedUrl("/importacao"));
        mvc.perform(post("/importacao/previa").with(user(LOGIN)).with(csrf()).param("acao", "importar"))
                .andExpect(redirectedUrl("/importacao"));
    }

    @Test
    void importacaoComPendenciasNaoGravaNada() throws Exception {
        // Arrange: falta o "para quem" do Mercado e do Salário
        MockHttpSession sessao = enviar(outubro());

        // Act
        mvc.perform(escolhas(sessao, "importar")
                        .param("paraQuemDoGrupo-0", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 linhas não podem ser importadas como estão")));

        // Assert
        assertThat(contarLancamentos()).isZero();
        assertThat(contarAjustes()).isZero();
    }

    // ----- gravação -----

    @Test
    void importaOsLancamentosComOrigemImportacaoEOSaldoInicialComoAjusteDaReserva() throws Exception {
        // Arrange
        MockHttpSession sessao = enviar(outubro());

        // Act
        mvc.perform(escolhas(sessao, "importar")
                        .param("paraQuemDoGrupo-0", String.valueOf(casa))
                        .param("paraQuemDoGrupo-2", String.valueOf(marco)))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"))
                .andExpect(flash().attribute("aviso", "Importação concluída: 4 lançamentos."));

        // Assert
        assertThat(jdbc.sql("""
                        SELECT l.tipo, l.valor, l.descricao, c.nome, d.nome, l.data_compra, l.mes_referencia, l.origem
                          FROM lancamento l
                          JOIN categoria c ON c.id = l.categoria_id
                          JOIN destinatario d ON d.id = l.destinatario_id
                         ORDER BY l.descricao""")
                .query((rs, n) -> String.join(" | ", rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)))
                .list())
                .containsExactly(
                        "DESPESA | 106.18 | 11 de 16 celular | Moto de teste | Marco | 2026-10-08 | 2026-10-01 | IMPORTACAO",
                        "DESPESA | 50.00 | Gasolina | Moto de teste | Marco | 2026-10-05 | 2026-10-01 | IMPORTACAO",
                        "DESPESA | 150.00 | Mercado | Alimentação de teste | Casa | 2026-10-03 | 2026-10-01 | IMPORTACAO",
                        "RECEITA | 5000.00 | Salário | Salário de teste | Marco | 2026-10-05 | 2026-10-01 | IMPORTACAO");
        assertThat(jdbc.sql("SELECT data, valor FROM ajuste_reserva")
                .query((rs, n) -> rs.getString(1) + " " + rs.getString(2)).list())
                .containsExactly("2026-09-30 1500.00");
        assertThat(sessao.getAttribute(ControladorImportacao.PLANILHAS_NA_SESSAO)).isNull();
    }

    @Test
    void recusaDeUmaLinhaNaGravacaoDesfazTudoEMostraOndeEstavaOProblema() throws Exception {
        // Arrange: descrição maior que a coluna aceita, só recusada pelo serviço de lançamentos
        byte[] planilha = new PlanilhaSintetica()
                .saldoInicial("1500.00")
                .despesa(LocalDate.of(2026, 10, 3), "150.00", "Mercado", "Alimentação")
                .despesa(LocalDate.of(2026, 10, 4), "10.00", "x".repeat(201), "Alimentação")
                .emBytes();
        MockHttpSession sessao = enviar(new MockMultipartFile("arquivos", "outubro.xlsx", TIPO_XLSX, planilha));

        // Act
        mvc.perform(post("/importacao/previa").session(sessao).with(user(LOGIN)).with(csrf())
                        .param("envio", envio(sessao))
                        .param("acao", "importar")
                        .param("mes-0", "2026-10")
                        .param("categoria-0", String.valueOf(alimentacao))
                        .param("paraQuemDoGrupo-0", String.valueOf(casa)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "outubro.xlsx, linha 6 das despesas: A descrição aceita no máximo 200 caracteres.")));

        // Assert
        assertThat(contarLancamentos()).isZero();
        assertThat(contarAjustes()).isZero();
    }

    @Test
    void escolhasDeUmEnvioAnteriorSaoRecusadasSemGravarNada() throws Exception {
        // Arrange: a prévia de outubro ficou aberta numa aba do navegador...
        MockHttpSession sessao = enviar(outubro());
        MockHttpServletRequestBuilder escolhasDeOutubro = escolhas(sessao, "importar")
                .param("paraQuemDoGrupo-0", String.valueOf(casa))
                .param("paraQuemDoGrupo-2", String.valueOf(marco));
        // ...e, em outra aba, foi enviado outro arquivo, com outras linhas nas mesmas posições
        byte[] outra = new PlanilhaSintetica()
                .despesa(LocalDate.of(2026, 11, 3), "80.00", "Farmácia", "Saúde")
                .emBytes();
        mvc.perform(multipart("/importacao").file(new MockMultipartFile("arquivos", "novembro.xlsx", TIPO_XLSX, outra))
                        .session(sessao).with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/importacao/previa"));

        // Act
        mvc.perform(escolhasDeOutubro)
                .andExpect(redirectedUrl("/importacao/previa"))
                .andExpect(flash().attribute("erro", "Outros arquivos foram enviados depois desta prévia (talvez em"
                        + " outra aba). Esta é a prévia do envio mais recente: confira as escolhas antes de importar."));

        // Assert
        assertThat(contarLancamentos()).isZero();
        assertThat(contarAjustes()).isZero();
    }

    // ----- importação repetida -----

    @Test
    void importarOMesmoMesDeNovoEhBloqueadoENaoDuplicaNada() throws Exception {
        // Arrange: outubro já foi importado
        importarOutubro();
        MockHttpSession sessao = enviar(outubro());

        // Act
        mvc.perform(escolhas(sessao, "importar")
                        .param("paraQuemDoGrupo-0", String.valueOf(casa))
                        .param("paraQuemDoGrupo-2", String.valueOf(marco)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("O mês 10/2026 (outubro.xlsx) já foi importado")));

        // Assert
        assertThat(contarLancamentos()).isEqualTo(4);
        assertThat(contarAjustes()).isEqualTo(1);
    }

    @Test
    void importarOutroMesDepoisNaoRepeteOAjusteDaReserva() throws Exception {
        // Arrange: outubro já foi importado; o L8 de novembro é só o saldo final de outubro
        importarOutubro();
        byte[] planilha = new PlanilhaSintetica()
                .saldoInicial("1800.00")
                .despesa(LocalDate.of(2026, 11, 3), "80.00", "Mercado", "Alimentação")
                .emBytes();
        MockHttpSession sessao = enviar(new MockMultipartFile("arquivos", "novembro.xlsx", TIPO_XLSX, planilha));
        String pagina = mvc.perform(get("/importacao/previa").session(sessao).with(user(LOGIN)))
                .andReturn().getResponse().getContentAsString();

        // Act
        mvc.perform(post("/importacao/previa").session(sessao).with(user(LOGIN)).with(csrf())
                        .param("envio", envio(sessao))
                        .param("acao", "importar")
                        .param("mes-0", "2026-11")
                        .param("categoria-0", String.valueOf(alimentacao))
                        .param("paraQuemDoGrupo-0", String.valueOf(casa)))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-11"));

        // Assert
        assertThat(pagina).contains("O saldo inicial já foi importado antes e não será gravado de novo");
        assertThat(contarLancamentos()).isEqualTo(5);
        assertThat(jdbc.sql("SELECT data, valor FROM ajuste_reserva")
                .query((rs, n) -> rs.getString(1) + " " + rs.getString(2)).list())
                .containsExactly("2026-09-30 1500.00");
    }

    /**
     * Uma prévia montada antes de outra importação ser gravada (em outra aba, por exemplo) não
     * sabe que o mês já foi importado. A gravação confere de novo, dentro da transação.
     */
    @Test
    void gravacaoConfereDeNovoOMesJaImportadoDentroDaTransacao() throws Exception {
        // Arrange: a prévia de outubro, montada como se nada tivesse sido importado
        importarOutubro();
        PlanilhaLida outubro = LeitorDaPlanilha.ler("outubro.xlsx", new ByteArrayInputStream(outubro().getBytes()));
        EscolhasDaImportacao escolhas = EscolhasDaImportacao.dosCampos(Map.of(
                "mes-0", "2026-10",
                "categoria-0", String.valueOf(alimentacao),
                "categoria-1", String.valueOf(moto),
                "categoria-2", String.valueOf(salario),
                "paraQuemDoGrupo-0", String.valueOf(casa),
                "paraQuemDoGrupo-1", String.valueOf(marco),
                "paraQuemDoGrupo-2", String.valueOf(marco)));
        PreviaDaImportacao previaAntiga = PreviaDaImportacao.montar(List.of(outubro), escolhas,
                categorias.listarTodas(), destinatarios.listarTodos(), PreviaDaImportacao.ImportacoesAnteriores.NENHUMA);
        assertThat(previaAntiga.podeImportar()).isTrue();

        // Act e Assert
        assertThatThrownBy(() -> gravacao.gravar(previaAntiga))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O mês 10/2026 (outubro.xlsx) já foi importado: importá-lo de novo duplicaria os lançamentos.");
        assertThat(contarLancamentos()).isEqualTo(4);
        assertThat(contarAjustes()).isEqualTo(1);
    }

    @Test
    void atualizarAPreviaNaoGravaNada() throws Exception {
        // Arrange
        MockHttpSession sessao = enviar(outubro());

        // Act
        mvc.perform(escolhas(sessao, "atualizar")
                        .param("paraQuemDoGrupo-0", String.valueOf(casa))
                        .param("paraQuemDoGrupo-2", String.valueOf(marco)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nenhuma pendência")));

        // Assert
        assertThat(contarLancamentos()).isZero();
    }

    // ----- apoio -----

    /**
     * Outubro de 2026, saldo inicial de R$ 1.500,00. Categorias da planilha: Alimentação (grupo 0),
     * Moto (grupo 1, com "Moto MT" → Marco) e Trabalho A (grupo 2, receita).
     */
    private static MockMultipartFile outubro() {
        byte[] planilha = new PlanilhaSintetica()
                .saldoInicial("1500.00")
                .despesa(LocalDate.of(2026, 10, 3), "150.00", "Mercado", "Alimentação")
                .despesa(LocalDate.of(2026, 10, 5), "50.00", "Gasolina", "Moto MT")
                .despesa(LocalDate.of(2026, 10, 8), "106.18", "11 de 16 celular", "Moto MT")
                .renda(LocalDate.of(2026, 10, 5), "5000.00", "Salário", "Trabalho A")
                .emBytes();
        return new MockMultipartFile("arquivos", "outubro.xlsx", TIPO_XLSX, planilha);
    }

    /** Envia e importa a planilha {@link #outubro()}: 4 lançamentos e o ajuste de R$ 1.500,00. */
    private void importarOutubro() throws Exception {
        MockHttpSession sessao = enviar(outubro());
        mvc.perform(escolhas(sessao, "importar")
                        .param("paraQuemDoGrupo-0", String.valueOf(casa))
                        .param("paraQuemDoGrupo-2", String.valueOf(marco)))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"));
    }

    private MockHttpSession enviar(MockMultipartFile arquivo) throws Exception {
        MockHttpSession sessao = new MockHttpSession();
        mvc.perform(multipart("/importacao").file(arquivo).session(sessao).with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/importacao/previa"));
        return sessao;
    }

    /** O mês e o mapeamento das categorias da planilha {@link #outubro()}, com a pessoa da linha 1 ("Moto MT"). */
    private MockHttpServletRequestBuilder escolhas(MockHttpSession sessao, String acao) {
        return post("/importacao/previa").session(sessao).with(user(LOGIN)).with(csrf())
                .param("envio", envio(sessao))
                .param("acao", acao)
                .param("mes-0", "2026-10")
                .param("categoria-0", String.valueOf(alimentacao))
                .param("categoria-1", String.valueOf(moto))
                .param("categoria-2", String.valueOf(salario))
                .param("paraQuemDaLinha-1", String.valueOf(marco))
                .param("paraQuemDaLinha-2", String.valueOf(marco));
    }

    /** O identificador do envio atual, que a página da prévia leva num campo oculto. */
    private static String envio(MockHttpSession sessao) {
        return ((PlanilhasEnviadas) sessao.getAttribute(ControladorImportacao.PLANILHAS_NA_SESSAO)).id();
    }

    private URI endereco(String caminho) {
        return URI.create("http://127.0.0.1:" + porta + caminho);
    }

    private void conferirQueVoltaParaOEnvioComOLimite(byte[]... arquivos) throws Exception {
        try (HttpClient navegador = entrarPeloNavegador()) {
            // Act
            HttpResponse<String> envio = enviarPeloNavegador(navegador, arquivos);

            // Assert
            assertThat(envio.statusCode()).isEqualTo(302);
            String destino = envio.headers().firstValue("Location").orElseThrow();
            assertThat(paginaPeloNavegador(navegador, URI.create(destino).getRawPath() + "?"
                    + URI.create(destino).getRawQuery())).contains(MENSAGEM_DO_LIMITE);
        }
    }

    /** Um navegador (com cookies) já conectado como {@link #LOGIN}, no servidor de verdade. */
    private HttpClient entrarPeloNavegador() throws Exception {
        usuarios.cadastrarSeAusente("Marco", LOGIN, SENHA, "@mt");
        HttpClient navegador = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        String token = campo(TOKEN_CSRF, paginaPeloNavegador(navegador, "/login"));
        HttpResponse<String> login = navegador.send(HttpRequest.newBuilder(endereco("/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("login=" + LOGIN + "&senha=" + SENHA
                                + "&_csrf=" + URLEncoder.encode(token, StandardCharsets.UTF_8)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(login.headers().firstValue("Location")).hasValueSatisfying(
                destino -> assertThat(destino).doesNotContain("erro"));
        return navegador;
    }

    /** Envia os arquivos pelo formulário da tela de envio, com o token CSRF da página. */
    private HttpResponse<String> enviarPeloNavegador(HttpClient navegador, byte[]... arquivos) throws Exception {
        String token = campo(TOKEN_CSRF, paginaPeloNavegador(navegador, "/importacao"));
        String fronteira = "fronteira-do-teste";
        return navegador.send(HttpRequest.newBuilder(endereco("/importacao"))
                        .header("Content-Type", "multipart/form-data; boundary=" + fronteira)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(corpoMultipart(fronteira, token, arquivos)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String paginaPeloNavegador(HttpClient navegador, String caminho) throws Exception {
        return navegador.send(HttpRequest.newBuilder(endereco(caminho)).build(), HttpResponse.BodyHandlers.ofString())
                .body();
    }

    private static String campo(Pattern padrao, String pagina) {
        Matcher campo = padrao.matcher(pagina);
        assertThat(campo.find()).as("campo " + padrao + " na página").isTrue();
        return campo.group(1);
    }

    /** O corpo que o navegador monta: uma parte com o token e uma parte por arquivo. */
    private static byte[] corpoMultipart(String fronteira, String token, byte[]... arquivos) {
        ByteArrayOutputStream corpo = new ByteArrayOutputStream();
        corpo.writeBytes(("--" + fronteira + "\r\n"
                + "Content-Disposition: form-data; name=\"_csrf\"\r\n\r\n"
                + token + "\r\n").getBytes(StandardCharsets.UTF_8));
        for (int indice = 0; indice < arquivos.length; indice++) {
            corpo.writeBytes(("--" + fronteira + "\r\n"
                    + "Content-Disposition: form-data; name=\"arquivos\"; filename=\"mes-" + (indice + 1) + ".xlsx\"\r\n"
                    + "Content-Type: " + TIPO_XLSX + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            corpo.writeBytes(arquivos[indice]);
            corpo.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        corpo.writeBytes(("--" + fronteira + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return corpo.toByteArray();
    }

    private int contarLancamentos() {
        return jdbc.sql("SELECT COUNT(*) FROM lancamento").query(Integer.class).single();
    }

    private int contarAjustes() {
        return jdbc.sql("SELECT COUNT(*) FROM ajuste_reserva").query(Integer.class).single();
    }
}
