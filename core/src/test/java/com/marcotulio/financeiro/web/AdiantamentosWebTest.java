package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.marcotulio.financeiro.cartao.CompraNoFechamento;
import com.marcotulio.financeiro.cartao.RegraCartao;
import com.marcotulio.financeiro.cartao.ServicoCartoes;
import com.marcotulio.financeiro.lancamento.DadosDaDivida;
import com.marcotulio.financeiro.lancamento.DadosDoAdiantamento;
import com.marcotulio.financeiro.lancamento.DividaRegistrada;
import com.marcotulio.financeiro.lancamento.OrigemLancamento;
import com.marcotulio.financeiro.lancamento.ServicoAdiantamentos;
import com.marcotulio.financeiro.lancamento.ServicoDividas;
import com.marcotulio.financeiro.lancamento.TipoDivida;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tela de adiantamento de dívida (RF12): controle de acesso, CSRF, validação e registro.
 *
 * <p>O exemplo é o do ERS: financiamento da moto da Ana, 6 × R$ 300,00 a partir de out/2026.
 * Pago em 10/10/2026, o saldo devedor é de R$ 1.500,00. Como o {@code LancamentosWebTest}, a
 * classe não é {@code @Transactional}; o {@code @AfterEach} apaga o que foi gravado.
 */
class AdiantamentosWebTest extends TesteDeIntegracao {

    private static final String LOGIN = "marco";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ServicoDividas dividas;

    @Autowired
    private ServicoAdiantamentos adiantamentos;

    @Autowired
    private ServicoCategorias categorias;

    @Autowired
    private ServicoDestinatarios destinatarios;

    @Autowired
    private ServicoUsuarios usuarios;

    @Autowired
    private ServicoCartoes cartoes;

    @Autowired
    private JdbcClient jdbc;

    private long ana;
    private DividaRegistrada moto;

    @BeforeEach
    void cadastraUmaDividaAtiva() {
        categorias.cadastrarSeAusente("Dívidas", TipoCategoria.DESPESA, true);
        ana = destinatarios.cadastrarSeAusente("Ana", "@ana").id();
        destinatarios.cadastrarSeAusente("Marco", "@mt");
        usuarios.cadastrarSeAusente("Marco", LOGIN, "senha-de-teste", "@mt");
        cartoes.cadastrarSeAusente("bmt", "Banco B", LOGIN, new RegraCartao(5, 12, CompraNoFechamento.PROXIMA));
        moto = registrarDivida("moto");
    }

    @AfterEach
    void apagaOQueOTesteGravou() {
        jdbc.sql("DELETE FROM adiantamento_divida").update();
        jdbc.sql("DELETE FROM lancamento").update();
        jdbc.sql("DELETE FROM divida").update();
        jdbc.sql("DELETE FROM fatura").update();
        jdbc.sql("DELETE FROM cartao").update();
        jdbc.sql("DELETE FROM usuario WHERE login = 'marco'").update();
        jdbc.sql("DELETE FROM destinatario WHERE marcacao_bot IN ('@mt', '@ana')").update();
        jdbc.sql("DELETE FROM categoria WHERE nome = 'Dívidas'").update();
    }

    // ----- controle de acesso e CSRF -----

    @Test
    void formularioExigeLogin() throws Exception {
        // Act e Assert
        mvc.perform(get("/adiantamentos/novo")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void registroExigeLogin() throws Exception {
        // Act
        mvc.perform(adiantamento().with(csrf())).andExpect(redirectedUrl("/login"));

        // Assert
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void recusaORegistroSemTokenCsrf() throws Exception {
        // Act
        mvc.perform(adiantamento().with(user(LOGIN))).andExpect(status().isForbidden());

        // Assert
        assertThat(contarAdiantamentos()).isZero();
    }

    // ----- formulário -----

    @Test
    void formularioTrazTodosOsCamposComOTokenCsrf() throws Exception {
        // Act e Assert
        mvc.perform(get("/adiantamentos/novo").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("name=\"dividaId\"")))
                .andExpect(content().string(containsString("name=\"valorPago\"")))
                .andExpect(content().string(containsString("name=\"valorAbatido\"")))
                .andExpect(content().string(containsString("name=\"dataPagamento\"")))
                .andExpect(content().string(containsString("name=\"cartaoId\"")))
                .andExpect(content().string(containsString("Banco B")));
    }

    @Test
    void formularioOfereceSoAsDividasAtivasComOParaQuem() throws Exception {
        // Arrange: a geladeira foi quitada.
        DividaRegistrada geladeira = registrarDivida("geladeira");
        adiantamentos.registrar(new DadosDoAdiantamento(geladeira.id(), new BigDecimal("1500.00"),
                new BigDecimal("1500.00"), LocalDate.of(2026, 10, 10), null));

        // Act e Assert
        mvc.perform(get("/adiantamentos/novo").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"" + moto.id() + "\"")))
                .andExpect(content().string(containsString("moto · Ana")))
                .andExpect(content().string(not(containsString("geladeira"))));
    }

    @Test
    void semDividaAtivaAvisaENaoMostraOFormulario() throws Exception {
        // Arrange
        adiantamentos.registrar(new DadosDoAdiantamento(moto.id(), new BigDecimal("1500.00"),
                new BigDecimal("1500.00"), LocalDate.of(2026, 10, 10), null));

        // Act e Assert
        mvc.perform(get("/adiantamentos/novo").with(user(LOGIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nenhuma dívida ativa.")))
                .andExpect(content().string(not(containsString("name=\"valorPago\""))));
    }

    // ----- registro -----

    @Test
    void registraOAdiantamentoEVoltaParaOsLancamentosDoMesDoPagamento() throws Exception {
        // Act: o exemplo do ERS, R$ 450,00 pagos e R$ 500,00 abatidos.
        mvc.perform(adiantamento().with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"))
                .andExpect(flash().attribute("aviso", "Adiantamento registrado."));

        // Assert
        Map<String, Object> linha = jdbc.sql("""
                        SELECT a.valor_abatido, a.status, l.valor, l.destinatario_id, a.criado_por
                          FROM adiantamento_divida a JOIN lancamento l ON l.id = a.lancamento_id
                        """).query().singleRow();
        assertThat(linha.get("valor_abatido")).hasToString("500.00");
        assertThat(linha.get("status")).isEqualTo("APLICADO");
        assertThat(linha.get("valor")).hasToString("450.00");
        assertThat(linha.get("destinatario_id")).isEqualTo(ana);
        assertThat(linha.get("criado_por")).isEqualTo(LOGIN);
        assertThat(dividas.saldoDevedor(moto.id(), YearMonth.of(2026, 10))).isEqualTo("1000.00");
    }

    @Test
    void quitacaoAvisaQueADividaFoiQuitada() throws Exception {
        // Act: R$ 1.400,00 pagos quitam o saldo de R$ 1.500,00.
        mvc.perform(adiantamento(Map.of("valorPago", "1.400,00", "valorAbatido", "1.500,00"))
                        .with(user(LOGIN)).with(csrf()))
                .andExpect(redirectedUrl("/lancamentos?mes=2026-10"))
                .andExpect(flash().attribute("aviso", "Adiantamento registrado: dívida quitada."));

        // Assert
        assertThat(jdbc.sql("SELECT status FROM divida WHERE id = ?").param(moto.id()).query(String.class).single())
                .isEqualTo("QUITADA");
    }

    // ----- validação -----

    @Test
    void mostraAMensagemQuandoOValorAbatidoPassaDoSaldo() throws Exception {
        // Act e Assert: a página volta com o que foi digitado, para corrigir.
        mvc.perform(adiantamento(Map.of("valorAbatido", "1.500,01")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "O valor abatido (R$ 1.500,01) é maior que o saldo devedor (R$ 1.500,00).")))
                .andExpect(content().string(containsString("value=\"1.500,01\"")));
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoOValorPagoPassaDoAbatido() throws Exception {
        // Act e Assert
        mvc.perform(adiantamento(Map.of("valorPago", "600,00")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "O valor pago (R$ 600,00) não pode ser maior que o valor abatido (R$ 500,00).")));
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoOValorEstaForaDoFormato() throws Exception {
        // Act e Assert
        mvc.perform(adiantamento(Map.of("valorAbatido", "500.5")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "Valor abatido inválido: use o formato 1.234,56 (vírgula antes dos centavos).")));
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoFaltaOValorPago() throws Exception {
        // Act e Assert
        mvc.perform(adiantamento(Map.of("valorPago", "")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Informe o valor pago.")));
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void mostraAMensagemQuandoFaltaADivida() throws Exception {
        // Act e Assert
        mvc.perform(adiantamento(Map.of("dividaId", "")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Escolha a dívida.")));
        assertThat(contarAdiantamentos()).isZero();
    }

    @Test
    void mostraAMensagemEmPortuguesQuandoADataNaoEhUmaData() throws Exception {
        // Act e Assert
        mvc.perform(adiantamento(Map.of("dataPagamento", "31/02/2026")).with(user(LOGIN)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Data do pagamento inválida.")));
        assertThat(contarAdiantamentos()).isZero();
    }

    // ----- auxiliares -----

    /** Financiamento de 6 × R$ 300,00 para a Ana, sem cartão, contratado em 10/10/2026. */
    private DividaRegistrada registrarDivida(String descricao) {
        return dividas.registrar(new DadosDaDivida(TipoDivida.FINANCIAMENTO, descricao, null,
                new BigDecimal("1800.00"), 6, ana, LocalDate.of(2026, 10, 10), null), OrigemLancamento.WEB);
    }

    /** O envio do exemplo do ERS (R$ 450,00 pagos, R$ 500,00 abatidos, em 10/10/2026), sem login nem CSRF. */
    private MockHttpServletRequestBuilder adiantamento() {
        return adiantamento(Map.of());
    }

    /** O mesmo envio, com alguns campos trocados (ver o {@code LancamentosWebTest}). */
    private MockHttpServletRequestBuilder adiantamento(Map<String, String> alteracoes) {
        Map<String, String> campos = new LinkedHashMap<>();
        campos.put("dividaId", String.valueOf(moto.id()));
        campos.put("valorPago", "450,00");
        campos.put("valorAbatido", "500,00");
        campos.put("dataPagamento", "2026-10-10");
        campos.put("cartaoId", "");
        campos.putAll(alteracoes);
        MockHttpServletRequestBuilder envio = post("/adiantamentos");
        campos.forEach(envio::param);
        return envio;
    }

    private int contarAdiantamentos() {
        return jdbc.sql("SELECT COUNT(*) FROM adiantamento_divida").query(Integer.class).single();
    }
}
