package com.marcotulio.financeiro.lancamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.marcotulio.financeiro.TesteDeIntegracao;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cadastro.ServicoUsuarios;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.cartao.CompraNoFechamento;
import com.marcotulio.financeiro.cartao.RegraCartao;
import com.marcotulio.financeiro.cartao.ServicoCartoes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Adiantamento e quitação antecipada de dívidas gravando de verdade no MySQL (RF12, RN06,
 * {@code maquinas-estado.md}, seções 2 e 5).
 *
 * <p>O exemplo base é o do ERS: um financiamento da moto em 6 parcelas de R$ 300,00, de out/2026
 * a mar/2027. Pago em 10/10/2026 (sem cartão, mês out/2026), o saldo devedor são as cinco
 * parcelas de nov/2026 em diante: R$ 1.500,00.
 *
 * <p>Como o {@code ServicoDividasTest}, a classe não é {@code @Transactional}: as faturas são
 * criadas em transações próprias. O {@code @AfterEach} apaga o que foi gravado.
 */
class ServicoAdiantamentosTest extends TesteDeIntegracao {

    private static final LocalDate DIA_DO_PAGAMENTO = LocalDate.of(2026, 10, 10);
    private static final YearMonth MES_DO_PAGAMENTO = YearMonth.of(2026, 10);

    @Autowired
    private ServicoAdiantamentos servico;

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
    private JdbcClient jdbc;

    private long categoriaDividas;
    private long marco;

    /** Banco B do Marco: fecha no dia 5 e vence no dia 12 (ERS, Apêndice B). */
    private long bmt;

    @BeforeEach
    void cadastraOQueUmAdiantamentoUsa() {
        categoriaDividas = categorias.cadastrarSeAusente("Dívidas", TipoCategoria.DESPESA, true).id();
        marco = destinatarios.cadastrarSeAusente("Marco", "@mt").id();
        usuarios.cadastrarSeAusente("Marco", "marco", "senha-de-teste", "@mt");
        bmt = cartoes.cadastrarSeAusente(
                "bmt", "Banco B", "marco", new RegraCartao(5, 12, CompraNoFechamento.PROXIMA)).id();
    }

    @AfterEach
    void apagaOQueOTesteGravou() {
        jdbc.sql("DELETE FROM adiantamento_divida").update();
        jdbc.sql("DELETE FROM lancamento").update();
        jdbc.sql("DELETE FROM divida").update();
        jdbc.sql("DELETE FROM fatura").update();
        jdbc.sql("DELETE FROM cartao").update();
        jdbc.sql("DELETE FROM usuario WHERE login = 'marco'").update();
        jdbc.sql("DELETE FROM destinatario WHERE marcacao_bot = '@mt'").update();
        jdbc.sql("DELETE FROM categoria WHERE nome = 'Dívidas'").update();
    }

    // ----- adiantamento -----

    @Test
    void exemploDoErsSaldoDe1500PagandoReais450EAbatendoReais500DeixaSaldoDe1000() {
        // Arrange
        DividaRegistrada moto = registrarMoto();
        assertThat(dividas.saldoDevedor(moto.id(), MES_DO_PAGAMENTO)).isEqualTo("1500.00");

        // Act
        AdiantamentoRegistrado adiantamento = servico.registrar(adiantamento(moto, "450.00", "500.00"));

        // Assert: o saldo cai exatamente o valor abatido.
        assertThat(dividas.saldoDevedor(moto.id(), MES_DO_PAGAMENTO)).isEqualTo("1000.00");
        assertThat(adiantamento.status()).isEqualTo(StatusAdiantamento.APLICADO);
        assertThat(adiantamento.valorAbatido()).isEqualTo("500.00");
        assertThat(adiantamento.dividaQuitada()).isFalse();

        // Assert: a parcela 6 saiu inteira; a 5 caiu para R$ 100,00; as demais não mudaram.
        assertThat(parcelas(moto)).containsExactly(
                "1 300.00 ativa", "2 300.00 ativa", "3 300.00 ativa", "4 300.00 ativa",
                "5 100.00 ativa", "6 300.00 excluida");
    }

    @Test
    void oPagamentoViraUmLancamentoNaCategoriaDividasComOParaQuemDaDivida() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act
        AdiantamentoRegistrado adiantamento = servico.registrar(adiantamento(moto, "450.00", "500.00"));

        // Assert: o lançamento do pagamento (RF12, RF01: sem cartão, o mês do pagamento).
        LancamentoRegistrado pagamento = adiantamento.pagamento();
        assertThat(pagamento.valor()).isEqualTo("450.00");
        assertThat(pagamento.tipo()).isEqualTo(TipoLancamento.DESPESA);
        assertThat(pagamento.categoriaId()).isEqualTo(categoriaDividas);
        assertThat(pagamento.destinatarioId()).isEqualTo(marco);
        assertThat(pagamento.descricao()).isEqualTo("Adiantamento moto");
        assertThat(pagamento.dataCompra()).isEqualTo(DIA_DO_PAGAMENTO);
        assertThat(pagamento.mesReferencia()).isEqualTo(MES_DO_PAGAMENTO);
        assertThat(pagamento.origem()).isEqualTo(OrigemLancamento.WEB);
        assertThat(pagamento.cartaoId()).isNull();
        // O pagamento não é uma parcela numerada (modelo de dados, seção 3.5).
        assertThat(pagamento.dividaId()).isNull();
        assertThat(pagamento.numeroParcela()).isNull();

        // Assert: a linha do adiantamento liga a dívida ao pagamento.
        Map<String, Object> linha = jdbc.sql("SELECT * FROM adiantamento_divida WHERE id = ?")
                .param(adiantamento.id()).query().singleRow();
        assertThat(linha.get("divida_id")).isEqualTo(moto.id());
        assertThat(linha.get("lancamento_id")).isEqualTo(pagamento.id());
        assertThat(linha.get("valor_abatido")).hasToString("500.00");
        assertThat(linha.get("status")).isEqualTo("APLICADO");
        assertThat(linha.get("criado_por")).isEqualTo("sistema");
    }

    @Test
    void abatimentoQueFechaParcelasInteirasExcluiAsUltimas() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act
        servico.registrar(adiantamento(moto, "600.00", "600.00"));

        // Assert
        assertThat(parcelas(moto)).containsExactly(
                "1 300.00 ativa", "2 300.00 ativa", "3 300.00 ativa", "4 300.00 ativa",
                "5 300.00 excluida", "6 300.00 excluida");
        assertThat(dividas.saldoDevedor(moto.id(), MES_DO_PAGAMENTO)).isEqualTo("900.00");
    }

    @Test
    void abatimentoQueNaoFechaUmaParcelaSoReduzAUltima() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act
        servico.registrar(adiantamento(moto, "180.00", "200.00"));

        // Assert
        assertThat(parcelas(moto)).containsExactly(
                "1 300.00 ativa", "2 300.00 ativa", "3 300.00 ativa", "4 300.00 ativa",
                "5 300.00 ativa", "6 100.00 ativa");
        assertThat(dividas.saldoDevedor(moto.id(), MES_DO_PAGAMENTO)).isEqualTo("1300.00");
    }

    @Test
    void comCartaoOPagamentoEntraNaFaturaEOSaldoEhOPosteriorAEla() {
        // Arrange: 10/10 é depois do fechamento do dia 5; a fatura é a de nov/2026 (RF14). O saldo
        // devedor passa a ser o das parcelas de dez/2026 em diante: 4 × R$ 300,00.
        DividaRegistrada moto = registrarMoto();
        DadosDoAdiantamento noCartao = new DadosDoAdiantamento(
                moto.id(), new BigDecimal("300.00"), new BigDecimal("300.00"), DIA_DO_PAGAMENTO, bmt);

        // Act
        AdiantamentoRegistrado adiantamento = servico.registrar(noCartao);

        // Assert
        LancamentoRegistrado pagamento = adiantamento.pagamento();
        assertThat(pagamento.cartaoId()).isEqualTo(bmt);
        assertThat(pagamento.faturaId()).isNotNull();
        assertThat(pagamento.mesReferencia()).isEqualTo(YearMonth.of(2026, 11));
        assertThat(dividas.saldoDevedor(moto.id(), YearMonth.of(2026, 11))).isEqualTo("900.00");
        assertThat(parcelas(moto)).last().isEqualTo("6 300.00 excluida");
    }

    // ----- quitação antecipada -----

    @Test
    void abaterTodoOSaldoQuitaADividaComADataDoPagamento() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act: paga R$ 1.400,00 e quita o saldo de R$ 1.500,00.
        AdiantamentoRegistrado quitacao = servico.registrar(adiantamento(moto, "1400.00", "1500.00"));

        // Assert: a parcela do próprio mês continua; as cinco a vencer saem.
        assertThat(quitacao.dividaQuitada()).isTrue();
        Map<String, Object> divida = jdbc.sql("SELECT status, data_quitacao FROM divida WHERE id = ?")
                .param(moto.id()).query().singleRow();
        assertThat(divida.get("status")).isEqualTo("QUITADA");
        assertThat(divida.get("data_quitacao")).hasToString("2026-10-10");
        assertThat(parcelas(moto)).containsExactly(
                "1 300.00 ativa", "2 300.00 excluida", "3 300.00 excluida", "4 300.00 excluida",
                "5 300.00 excluida", "6 300.00 excluida");
        assertThat(dividas.saldoDevedor(moto.id(), MES_DO_PAGAMENTO)).isEqualByComparingTo("0.00");
    }

    @Test
    void dividaQuitadaSaiDaListaDeDividasAtivas() {
        // Arrange
        DividaRegistrada moto = registrarMoto();
        DividaRegistrada celular = dividas.registrar(
                new ExemploDeDivida(marco, bmt).quantidade(3).dados(), OrigemLancamento.WEB);

        // Act
        servico.registrar(adiantamento(moto, "1500.00", "1500.00"));

        // Assert
        assertThat(dividas.listarAtivas()).extracting(DividaAtiva::id).containsExactly(celular.id());
    }

    // ----- recusas -----

    @Test
    void recusaValorAbatidoMaiorQueOSaldoDevedorENaoGravaNada() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act e Assert
        assertThatThrownBy(() -> servico.registrar(adiantamento(moto, "450.00", "1500.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor abatido (R$ 1.500,01) é maior que o saldo devedor (R$ 1.500,00).");
        assertThatNadaMudou(moto);
    }

    @Test
    void recusaValorPagoMaiorQueOAbatido() {
        // Arrange
        DividaRegistrada moto = registrarMoto();

        // Act e Assert
        assertThatThrownBy(() -> servico.registrar(adiantamento(moto, "500.01", "500.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor pago (R$ 500,01) não pode ser maior que o valor abatido (R$ 500,00).");
        assertThatNadaMudou(moto);
    }

    @Test
    void recusaAdiantamentoDeDividaQuitada() {
        // Arrange
        DividaRegistrada moto = registrarMoto();
        servico.registrar(adiantamento(moto, "1500.00", "1500.00"));

        // Act e Assert
        assertThatThrownBy(() -> servico.registrar(adiantamento(moto, "10.00", "10.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A dívida moto já está quitada.");
        assertThat(contar("adiantamento_divida")).isEqualTo(1);
    }

    @Test
    void recusaDividaInexistente() {
        // Arrange
        DadosDoAdiantamento semDivida = new DadosDoAdiantamento(
                -1L, new BigDecimal("450.00"), new BigDecimal("500.00"), DIA_DO_PAGAMENTO, null);

        // Act e Assert
        assertThatThrownBy(() -> servico.registrar(semDivida))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Dívida não encontrada: -1.");
    }

    @Test
    void recusaQuandoAParcelaAfetadaEstaNumaFaturaConferida() {
        // Arrange: celular em 3x no cartão (nov/2026, dez/2026 e jan/2027); a fatura da última,
        // que o abatimento alcança, já foi conferida.
        DividaRegistrada celular = registrarCelularEm3x();
        mudarStatusDaFaturaDaParcela(celular, 3, "CONFERIDA");

        // Act e Assert (RN06)
        assertThatThrownBy(() -> servico.registrar(adiantamento(celular, "50.00", "50.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A parcela celular 3/3 está numa fatura conferida ou paga e não pode ser"
                        + " alterada (RN06).");
        assertThatNadaMudou(celular);
    }

    @Test
    void recusaQuandoAParcelaAfetadaEstaNumaFaturaPaga() {
        // Arrange: R$ 150,00 excluem a terceira parcela (R$ 106,18) e reduzem a segunda, cuja
        // fatura já foi paga.
        DividaRegistrada celular = registrarCelularEm3x();
        mudarStatusDaFaturaDaParcela(celular, 2, "PAGA");

        // Act e Assert (RN06)
        assertThatThrownBy(() -> servico.registrar(adiantamento(celular, "150.00", "150.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("celular 2/3 está numa fatura conferida ou paga");
        assertThatNadaMudou(celular);
    }

    @Test
    void faturaConferidaDeUmaParcelaNaoAfetadaNaoImpedeOAdiantamento() {
        // Arrange: a fatura da segunda parcela está conferida, mas R$ 50,00 só alcançam a terceira.
        DividaRegistrada celular = registrarCelularEm3x();
        mudarStatusDaFaturaDaParcela(celular, 2, "CONFERIDA");

        // Act
        servico.registrar(adiantamento(celular, "50.00", "50.00"));

        // Assert
        assertThat(parcelas(celular)).containsExactly("1 106.18 ativa", "2 106.18 ativa", "3 56.18 ativa");
    }

    // ----- auxiliares -----

    /** Financiamento da moto: 6 × R$ 300,00, sem cartão, contratado em 10/10/2026. */
    private DividaRegistrada registrarMoto() {
        return dividas.registrar(new ExemploDeDivida(marco, null)
                        .tipo(TipoDivida.FINANCIAMENTO)
                        .descricao("moto")
                        .totalDe("1800.00")
                        .quantidade(6)
                        .dados(),
                OrigemLancamento.WEB);
    }

    /** {@code celular 3x 106,18 bmt}, comprado em 10/10/2026: parcelas de nov/2026 a jan/2027. */
    private DividaRegistrada registrarCelularEm3x() {
        return dividas.registrar(new ExemploDeDivida(marco, bmt).quantidade(3).dados(), OrigemLancamento.WEB);
    }

    /** Pago em 10/10/2026, sem cartão. */
    private static DadosDoAdiantamento adiantamento(DividaRegistrada divida, String pago, String abatido) {
        return new DadosDoAdiantamento(
                divida.id(), new BigDecimal(pago), new BigDecimal(abatido), DIA_DO_PAGAMENTO, null);
    }

    /** No MVP 1 nenhuma fatura sai de ABERTA pela aplicação (RF15): o teste muda direto no banco. */
    private void mudarStatusDaFaturaDaParcela(DividaRegistrada divida, int numeroParcela, String status) {
        jdbc.sql("""
                        UPDATE fatura SET status = ?
                         WHERE id = (SELECT fatura_id FROM lancamento WHERE divida_id = ? AND numero_parcela = ?)
                        """)
                .params(status, divida.id(), numeroParcela)
                .update();
    }

    /** Cada parcela como "número valor situação", em ordem de número. */
    private List<String> parcelas(DividaRegistrada divida) {
        return jdbc.sql("""
                        SELECT numero_parcela, valor, excluido_em FROM lancamento
                         WHERE divida_id = ? ORDER BY numero_parcela
                        """)
                .param(divida.id())
                .query((rs, n) -> rs.getInt(1) + " " + rs.getBigDecimal(2) + " "
                        + (rs.getObject(3) == null ? "ativa" : "excluida"))
                .list();
    }

    /** Nenhum pagamento, nenhum adiantamento e nenhuma parcela alterada: a transação desfez tudo. */
    private void assertThatNadaMudou(DividaRegistrada divida) {
        assertThat(contar("adiantamento_divida")).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM lancamento WHERE divida_id IS NULL")
                .query(Integer.class).single()).isZero();
        assertThat(parcelas(divida)).allMatch(parcela -> parcela.endsWith("ativa"));
        assertThat(jdbc.sql("SELECT SUM(valor) FROM lancamento WHERE divida_id = ?")
                .param(divida.id()).query(BigDecimal.class).single())
                .isEqualByComparingTo(divida.valorTotal());
    }

    private int contar(String tabela) {
        return jdbc.sql("SELECT COUNT(*) FROM " + tabela).query(Integer.class).single();
    }
}
