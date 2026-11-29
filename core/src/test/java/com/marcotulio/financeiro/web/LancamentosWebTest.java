package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.marcotulio.financeiro.TesteDeIntegracao;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cadastro.ServicoUsuarios;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.cartao.CompraNoFechamento;
import com.marcotulio.financeiro.cartao.RegraCartao;
import com.marcotulio.financeiro.cartao.ServicoCartoes;
import com.marcotulio.financeiro.lancamento.DadosDaDivida;
import com.marcotulio.financeiro.lancamento.DadosDoLancamento;
import com.marcotulio.financeiro.lancamento.DividaRegistrada;
import com.marcotulio.financeiro.lancamento.LancamentoRegistrado;
import com.marcotulio.financeiro.lancamento.OrigemLancamento;
import com.marcotulio.financeiro.lancamento.ServicoDividas;
import com.marcotulio.financeiro.lancamento.ServicoLancamentos;
import com.marcotulio.financeiro.lancamento.TipoDivida;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tela de lançamentos (RF01, RF12, RF13, RNF09): controle de acesso, CSRF, validação, registro,
 * lista do mês e edição.
 *
 * <p>Como o {@code ServicoLancamentosTest}, esta classe não é {@code @Transactional}: a fatura de
 * uma compra no cartão é criada numa transação própria. O {@code @AfterEach} apaga o que foi
 * gravado (só no teste: a aplicação nunca exclui).
 */
class LancamentosWebTest extends TesteDeIntegracao {

    private static final String LOGIN = "marco";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ServicoLancamentos lancamentos;

    @Autowired
    private ServicoDividas dividas;

    @Autowired
    private ServicoCategorias categorias;

    @Autowired
    private ServicoDestinatarios destinatarios;

    @Autowired
    private ServicoUsuarios usuarios;

    @Autowired
    private ServicoCartoes cartoes;

    @Autowired
    private Clock relogio;

    @Autowired
    private JdbcClient jdbc;

    private long alimentacao;
    private long salario;
    private long casa;

    /** Banco B do Marco: fecha no dia 5 e vence no dia 12 (ERS, Apêndice B). */
    private long bmt;

    @BeforeEach
    void cadastraOQueUmLancamentoUsa() {
        alimentacao = categorias.cadastrarSeAusente("Alimentação de teste", TipoCategoria.DESPESA, true).id();
        salario = categorias.cadastrarSeAusente("Salário de teste", TipoCategoria.RECEITA, true).id();
        categorias.cadastrarSeAusente("Dívidas", TipoCategoria.DESPESA, true);
        casa = destinatarios.cadastrarSeAusente("Casa", "@casa").id();
        destinatarios.cadastrarSeAusente("Ana", "@ana");
        destinatarios.cadastrarSeAusente("Marco", "@mt");
        usuarios.cadastrarSeAusente("Marco", LOGIN, "senha-de-teste", "@mt");
        bmt = cartoes.cadastrarSeAusente(
                "bmt", "Banco B", LOGIN, new RegraCartao(5, 12, CompraNoFechamento.PROXIMA)).id();
    }

    @AfterEach
    void apagaOQueOTesteGravou() {
        jdbc.sql("DELETE FROM lancamento").update();
        jdbc.sql("DELETE FROM divida").update();
        jdbc.sql("DELETE FROM fatura").update();
        jdbc.sql("DELETE FROM cartao").update();
        jdbc.sql("DELETE FROM usuario WHERE login = 'marco'").update();
        jdbc.sql("DELETE FROM destinatario WHERE marcacao_bot IN ('@mt', '@ana', '@casa')").update();
        jdbc.sql("DELETE FROM categoria WHERE nome IN ('Alimentação de teste', 'Salário de teste', 'Dívidas')")
                .update();
    }

    // ----- controle de acesso e CSRF -----

    @Test
    void listaExigeLogin() throws Exception {
        // Act e Assert
        mvc.perform(get("/lancamentos")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void formularioExigeLogin() throws Exception {
        // Act e Assert
        mvc.perform(get("/lancamentos/novo")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void registroExigeLogin() throws Exception {
        // Act
        mvc.perform(post("/lancamentos").with(csrf()).param("valor", "10,00"))
                .andExpect(redirectedUrl("/login"));

        // Assert
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void recusaORegistroSemTokenCsrf() throws Exception {
        // Act
        mvc.perform(mercado().with(user(LOGIN)))
                .andExpect(status().isForbidden());

        // Assert
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void recusaAEdicaoSemTokenCsrf() throws Exception {
        // Arrange
        LancamentoRegistrado original = registrarMercado();

        // Act
        mvc.perform(post("/lancamentos/" + original.id()).with(user(LOGIN))
                        .param("tipo", "DESPESA")
                        .param("valor", "1,00")
                        .param("descricao", "Alterado sem CSRF")
                        .param("categoriaId", String.valueOf(alimentacao))
                        .param("destinatarioId", String.valueOf(casa))
                        .param("dataCompra", "2026-10-10"))
                .andExpect(status().isForbidden());

        // Assert
        assertThat(linhaDoLancamento(original.id()).get("descricao")).isEqualTo("Mercado");
    }

    // ----- formulário -----

    @Test
    void formularioTrazTodosOsCamposComOTokenCsrf() throws Exception {
        // Act e Assert
        mvc.perform(get("/lancamentos/novo").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("name=\"tipo\"")))
                .andExpect(content().string(containsString("name=\"valor\"")))
                .andExpect(content().string(containsString("name=\"descricao\"")))
                .andExpect(content().string(containsString("name=\"categoriaId\"")))
                .andExpect(content().string(containsString("name=\"destinatarioId\"")))
                .andExpect(content().string(containsString("name=\"dataCompra\"")))
                .andExpect(content().string(containsString("name=\"cartaoId\"")))
                .andExpect(content().string(containsString("name=\"parcelas\"")))
                .andExpect(content().string(containsString("name=\"mesReferencia\"")));
    }

    @Test
    void formularioNaoPreSelecionaParaQuem() throws Exception {
        // Act
        String pagina = mvc.perform(get("/lancamentos/novo").with(user(LOGIN)))
                .andReturn().getResponse().getContentAsString();

        // Assert: há uma opção por destinatário, e nenhuma vem marcada (RF13).
        List<String> opcoes = camposComONome(pagina, "destinatarioId");
        assertThat(opcoes).hasSize(3);
        assertThat(opcoes).noneMatch(campo -> campo.contains("checked"));
    }

    @Test
    void formularioOfereceSoCartoesECategoriasAtivos() throws Exception {
        // Arrange
        categorias.cadastrarSeAusente("Categoria inativa de teste", TipoCategoria.DESPESA, false);

        // Act e Assert
        mvc.perform(get("/lancamentos/novo").with(user(LOGIN)))
                .andExpect(content().string(containsString("Alimentação de teste")))
                .andExpect(content().string(containsString("Banco B")))
                .andExpect(content().string(not(containsString("Categoria inativa de teste"))));
        jdbc.sql("DELETE FROM categoria WHERE nome = 'Categoria inativa de teste'").update();
    }

    @Test
    void htmxEhServidoPelaPropriaAplicacao() throws Exception {
        // Arrange
        String pagina = mvc.perform(get("/lancamentos/novo").with(user(LOGIN)))
                .andReturn().getResponse().getContentAsString();

        // Act: o endereço do script, como a página o escreveu.
        Matcher script = Pattern.compile("<script src=\"(/webjars/htmx\\.org/[^\"]+/htmx\\.min\\.js)\"")
                .matcher(pagina);

        // Assert: o arquivo é local e é servido pela aplicação; nenhuma CDN.
        assertThat(script.find()).as("script do HTMX na página").isTrue();
        mvc.perform(get(script.group(1)).with(user(LOGIN))).andExpect(status().isOk());
        assertThat(pagina).doesNotContain("https://");
    }

    // ----- registro -----

    @Test
    void registraLancamentoComValorNoFormatoBrasileiro() throws Exception {
        // Act: R$ 1.234,56 de mercado para a casa, em 10/10/2026, sem cartão.
        mvc.perform(mercado().with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"));

        // Assert
        Map<String, Object> linha = jdbc.sql("SELECT * FROM lancamento").query().singleRow();
        assertThat(linha.get("valor")).hasToString("1234.56");
        assertThat(linha.get("descricao")).isEqualTo("Mercado");
        assertThat(linha.get("destinatario_id")).isEqualTo(casa);
        assertThat(linha.get("mes_referencia")).hasToString("2026-10-01");
        assertThat(linha.get("origem")).isEqualTo("WEB");
        assertThat(linha.get("criado_por")).isEqualTo(LOGIN);
    }

    @Test
    void registraNoCartaoNoMesDaFatura() throws Exception {
        // Act: 10/10 é depois do fechamento do dia 5; a fatura vence em 12/11 (RF14).
        mvc.perform(mercado(Map.of("cartaoId", String.valueOf(bmt))).with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-11"));

        // Assert
        Map<String, Object> linha = jdbc.sql("SELECT * FROM lancamento").query().singleRow();
        assertThat(linha.get("cartao_id")).isEqualTo(bmt);
        assertThat(linha.get("mes_referencia")).hasToString("2026-11-01");
    }

    @Test
    void registraComOMesDeReferenciaInformado() throws Exception {
        // Act
        mvc.perform(mercado(Map.of("mesReferencia", "2026-12")).with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-12"));

        // Assert
        assertThat(jdbc.sql("SELECT mes_referencia FROM lancamento").query(String.class).single())
                .isEqualTo("2026-12-01");
    }

    @Test
    void registraCompraParceladaComUmaParcelaPorMes() throws Exception {
        // Act: R$ 100,00 em 3 vezes no cartão; a primeira parcela entra na fatura de novembro.
        mvc.perform(mercado(Map.of("valor", "100,00", "cartaoId", String.valueOf(bmt), "parcelas", "3"))
                        .with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-11"));

        // Assert: parcelas de R$ 33,34 + 33,33 + 33,33, na categoria Dívidas (RF12, ADR-005).
        List<Map<String, Object>> parcelas = jdbc.sql("""
                        SELECT l.descricao, l.valor, l.mes_referencia, c.nome AS categoria
                          FROM lancamento l JOIN categoria c ON c.id = l.categoria_id
                         ORDER BY l.numero_parcela
                        """).query().listOfRows();
        assertThat(parcelas).extracting(p -> p.get("descricao"))
                .containsExactly("Mercado 1/3", "Mercado 2/3", "Mercado 3/3");
        assertThat(parcelas).extracting(p -> p.get("valor").toString())
                .containsExactly("33.34", "33.33", "33.33");
        assertThat(parcelas).extracting(p -> p.get("mes_referencia").toString())
                .containsExactly("2026-11-01", "2026-12-01", "2027-01-01");
        assertThat(parcelas).extracting(p -> p.get("categoria")).containsOnly("Dívidas");
    }

    // ----- validação -----

    @Test
    void mostraAMensagemQuandoOValorEstaForaDoFormato() throws Exception {
        // Act e Assert: a página volta com o que foi digitado, para corrigir.
        mvc.perform(mercado(Map.of("valor", "12.50")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "Valor inválido: use o formato 1.234,56 (vírgula antes dos centavos).")))
                .andExpect(content().string(containsString("value=\"12.50\"")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoFaltaOParaQuem() throws Exception {
        // Act e Assert
        mvc.perform(mercado(Map.of("destinatarioId", "")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Informe para quem é o lançamento.")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoACategoriaEhDeOutroTipo() throws Exception {
        // Act e Assert
        mvc.perform(mercado(Map.of("categoriaId", String.valueOf(salario))).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "A categoria Salário de teste é de receita e não pode classificar uma despesa.")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoOMesDeReferenciaEhAnteriorAoDaCompra() throws Exception {
        // Act e Assert (RN02)
        mvc.perform(mercado(Map.of("mesReferencia", "2026-09")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "O mês de referência (09/2026) não pode ser anterior ao mês da compra (10/2026).")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemEmPortuguesQuandoADataNaoEhUmaData() throws Exception {
        // Act e Assert: sem o messages.properties, a mensagem do Spring viria em inglês.
        mvc.perform(mercado(Map.of("dataCompra", "31/02/2026")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Data da compra inválida.")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoAsParcelasNaoSaoUmNumero() throws Exception {
        // Act e Assert
        mvc.perform(mercado(Map.of("parcelas", "três")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Quantidade de parcelas inválida.")));
        assertThat(contarLancamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoAParcelaEhUnica() throws Exception {
        // Act e Assert
        mvc.perform(mercado(Map.of("parcelas", "1")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Uma dívida tem pelo menos 2 parcelas.")));
        assertThat(contarLancamentos()).isZero();
    }

    // ----- lista do mês -----

    @Test
    void listaOsLancamentosDoMesComLinkDeEdicaoESemExclusao() throws Exception {
        // Arrange
        LancamentoRegistrado mercado = registrarMercado();

        // Act e Assert
        mvc.perform(get("/lancamentos").param("mes", "2026-10").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("outubro de 2026")))
                .andExpect(content().string(containsString("Mercado")))
                .andExpect(content().string(containsString("1.234,56")))
                .andExpect(content().string(containsString("Alimentação de teste")))
                .andExpect(content().string(containsString("Casa")))
                .andExpect(content().string(containsString("href=\"/lancamentos/" + mercado.id() + "/editar\"")))
                .andExpect(content().string(not(containsString("xclu"))));
    }

    @Test
    void listaNaoMostraLancamentosDeOutroMes() throws Exception {
        // Arrange
        registrarMercado();

        // Act e Assert
        mvc.perform(get("/lancamentos").param("mes", "2026-11").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("novembro de 2026")))
                .andExpect(content().string(not(containsString("Mercado"))));
    }

    @Test
    void semMesInformadoAListaEhADoMesCorrente() throws Exception {
        // Arrange
        String mesCorrente = YearMonth.now(relogio).toString();

        // Act e Assert: o link para o mês seguinte prova qual mês está na tela.
        mvc.perform(get("/lancamentos").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "href=\"/lancamentos?mes=" + YearMonth.parse(mesCorrente).plusMonths(1) + "\"")));
    }

    @Test
    void parcelaDeDividaApareceNaListaSemLinkDeEdicao() throws Exception {
        // Arrange
        DividaRegistrada divida = dividas.registrar(new DadosDaDivida(TipoDivida.PARCELAMENTO_CARTAO, "Celular",
                null, new BigDecimal("300.00"), 3, casa, LocalDate.of(2026, 10, 10), bmt), OrigemLancamento.WEB);
        long primeira = divida.parcelas().getFirst().id();

        // Act e Assert
        mvc.perform(get("/lancamentos").param("mes", "2026-11").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Celular 1/3")))
                .andExpect(content().string(not(containsString("/lancamentos/" + primeira + "/editar"))));
    }

    // ----- edição -----

    @Test
    void edicaoMostraOFormularioPreenchido() throws Exception {
        // Arrange
        LancamentoRegistrado mercado = registrarMercado();

        // Act e Assert
        mvc.perform(get("/lancamentos/" + mercado.id() + "/editar").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/lancamentos/" + mercado.id() + "\"")))
                .andExpect(content().string(containsString("value=\"1.234,56\"")))
                .andExpect(content().string(containsString("value=\"Mercado\"")))
                .andExpect(content().string(containsString("value=\"2026-10-10\"")))
                .andExpect(content().string(not(containsString("name=\"parcelas\""))));
    }

    @Test
    void edicaoGravaAsAlteracoesEVoltaParaOMes() throws Exception {
        // Act
        LancamentoRegistrado mercado = registrarMercado();
        mvc.perform(post("/lancamentos/" + mercado.id()).with(user(LOGIN)).with(csrf())
                        .param("tipo", "DESPESA")
                        .param("valor", "99,90")
                        .param("descricao", "Feira")
                        .param("categoriaId", String.valueOf(alimentacao))
                        .param("destinatarioId", String.valueOf(casa))
                        .param("dataCompra", "2026-10-10"))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"));

        // Assert
        Map<String, Object> linha = linhaDoLancamento(mercado.id());
        assertThat(linha.get("valor")).hasToString("99.90");
        assertThat(linha.get("descricao")).isEqualTo("Feira");
        assertThat(linha.get("atualizado_por")).isEqualTo(LOGIN);
    }

    @Test
    void edicaoInvalidaMostraAMensagemENaoAlteraNada() throws Exception {
        // Arrange
        LancamentoRegistrado mercado = registrarMercado();

        // Act e Assert
        mvc.perform(post("/lancamentos/" + mercado.id()).with(user(LOGIN)).with(csrf())
                        .param("tipo", "DESPESA")
                        .param("valor", "0")
                        .param("descricao", "Feira")
                        .param("categoriaId", String.valueOf(alimentacao))
                        .param("destinatarioId", String.valueOf(casa))
                        .param("dataCompra", "2026-10-10"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("O valor deve ser maior que zero.")));
        assertThat(linhaDoLancamento(mercado.id()).get("descricao")).isEqualTo("Mercado");
    }

    @Test
    void edicaoDeParcelaDeDividaMostraAMensagem() throws Exception {
        // Arrange
        DividaRegistrada divida = dividas.registrar(new DadosDaDivida(TipoDivida.FINANCIAMENTO, "Moto",
                null, new BigDecimal("300.00"), 3, casa, LocalDate.of(2026, 10, 10), null), OrigemLancamento.WEB);
        long primeira = divida.parcelas().getFirst().id();

        // Act e Assert
        mvc.perform(post("/lancamentos/" + primeira).with(user(LOGIN)).with(csrf())
                        .param("tipo", "DESPESA")
                        .param("valor", "1,00")
                        .param("descricao", "Moto")
                        .param("categoriaId", String.valueOf(alimentacao))
                        .param("destinatarioId", String.valueOf(casa))
                        .param("dataCompra", "2026-10-10"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("não pode ser editado como um lançamento avulso")));
    }

    @Test
    void edicaoDeLancamentoInexistenteNaoEncontraNada() throws Exception {
        // Act e Assert
        mvc.perform(get("/lancamentos/999999/editar").with(user(LOGIN)))
                .andExpect(status().isNotFound());
    }

    // ----- auxiliares -----

    /** O envio do formulário de R$ 1.234,56 de mercado para a casa, em 10/10/2026, sem CSRF nem login. */
    private MockHttpServletRequestBuilder mercado() {
        return mercado(Map.of());
    }

    /**
     * O mesmo envio, com alguns campos trocados. Os campos são montados num mapa antes: chamar
     * {@code param} duas vezes com o mesmo nome enviaria os dois valores, e não só o último.
     */
    private MockHttpServletRequestBuilder mercado(Map<String, String> alteracoes) {
        Map<String, String> campos = new LinkedHashMap<>();
        campos.put("tipo", "DESPESA");
        campos.put("valor", "1.234,56");
        campos.put("descricao", "Mercado");
        campos.put("categoriaId", String.valueOf(alimentacao));
        campos.put("destinatarioId", String.valueOf(casa));
        campos.put("dataCompra", "2026-10-10");
        campos.put("cartaoId", "");
        campos.put("parcelas", "");
        campos.put("mesReferencia", "");
        campos.putAll(alteracoes);
        MockHttpServletRequestBuilder envio = post("/lancamentos");
        campos.forEach(envio::param);
        return envio;
    }

    private LancamentoRegistrado registrarMercado() {
        return lancamentos.registrar(new DadosDoLancamento(TipoLancamento.DESPESA, new BigDecimal("1234.56"),
                "Mercado", alimentacao, casa, LocalDate.of(2026, 10, 10), null, null), OrigemLancamento.WEB);
    }

    /** As tags {@code <input>} da página com o {@code name} informado. */
    private static List<String> camposComONome(String pagina, String nome) {
        Matcher campos = Pattern.compile("<input[^>]*name=\"" + nome + "\"[^>]*>").matcher(pagina);
        return campos.results().map(resultado -> resultado.group()).toList();
    }

    private Map<String, Object> linhaDoLancamento(long id) {
        return jdbc.sql("SELECT * FROM lancamento WHERE id = ?").param(id).query().singleRow();
    }

    private int contarLancamentos() {
        return jdbc.sql("SELECT COUNT(*) FROM lancamento").query(Integer.class).single();
    }
}
