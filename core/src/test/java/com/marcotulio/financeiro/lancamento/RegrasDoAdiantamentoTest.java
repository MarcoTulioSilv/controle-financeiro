package com.marcotulio.financeiro.lancamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Regras do adiantamento de dívida que não dependem do banco (RF12, ADR-005,
 * {@code maquinas-estado.md}, seção 5). Testes unitários puros: sem Spring e sem MySQL.
 *
 * <p>As parcelas abatíveis são identificadas pelo id do lançamento; nos testes, o id é o próprio
 * número da parcela, para facilitar a leitura.
 */
class RegrasDoAdiantamentoTest {

    private static final long MOTO = 7L;

    // ----- campos obrigatórios -----

    @Test
    void dadosCompletosPassamNaConferenciaDosObrigatorios() {
        // Act e Assert: não lança exceção; o cartão é opcional.
        RegrasDoAdiantamento.exigirCamposObrigatorios(adiantamento("450.00", "500.00"));
    }

    @Test
    void dadosAusentesSaoRecusados() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.exigirCamposObrigatorios(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe os dados do adiantamento.");
    }

    @Test
    void dividaEhObrigatoria() {
        // Arrange
        DadosDoAdiantamento semDivida = new DadosDoAdiantamento(
                null, new BigDecimal("450.00"), new BigDecimal("500.00"), LocalDate.of(2026, 12, 10), null);

        // Act e Assert
        assertThatThrownBy(() -> RegrasDoAdiantamento.exigirCamposObrigatorios(semDivida))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Escolha a dívida.");
    }

    @Test
    void valorPagoEhObrigatorio() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.exigirCamposObrigatorios(adiantamento(null, "500.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe o valor pago.");
    }

    @Test
    void valorAbatidoEhObrigatorio() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.exigirCamposObrigatorios(adiantamento("450.00", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe o valor abatido.");
    }

    @Test
    void dataDoPagamentoEhObrigatoria() {
        // Arrange
        DadosDoAdiantamento semData = new DadosDoAdiantamento(
                MOTO, new BigDecimal("450.00"), new BigDecimal("500.00"), null, null);

        // Act e Assert
        assertThatThrownBy(() -> RegrasDoAdiantamento.exigirCamposObrigatorios(semData))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe a data do pagamento.");
    }

    // ----- valor pago e valor abatido -----

    @Test
    void valorPagoMenorQueOAbatidoEhAceitoEOsDoisFicamComEscala2() {
        // Act: paga R$ 450 e abate R$ 500, com R$ 50,00 de desconto (ERS, RF12).
        RegrasDoAdiantamento.ValoresConferidos valores =
                RegrasDoAdiantamento.conferirValores(new BigDecimal("450"), new BigDecimal("500.0"));

        // Assert
        assertThat(valores.pago()).isEqualTo("450.00");
        assertThat(valores.abatido()).isEqualTo("500.00");
    }

    @Test
    void valorPagoIgualAoAbatidoEhAceito() {
        // Act: sem desconto.
        RegrasDoAdiantamento.ValoresConferidos valores =
                RegrasDoAdiantamento.conferirValores(new BigDecimal("500.00"), new BigDecimal("500.00"));

        // Assert
        assertThat(valores.pago()).isEqualByComparingTo(valores.abatido());
    }

    @Test
    void valorPagoMaiorQueOAbatidoEhRecusado() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.conferirValores(
                        new BigDecimal("500.01"), new BigDecimal("500.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor pago (R$ 500,01) não pode ser maior que o valor abatido (R$ 500,00).");
    }

    @Test
    void valorPagoPrecisaSerPositivo() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.conferirValores(BigDecimal.ZERO, new BigDecimal("500.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor pago deve ser maior que zero.");
    }

    @Test
    void valorAbatidoPrecisaSerPositivo() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.conferirValores(
                        new BigDecimal("450.00"), new BigDecimal("-500.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor abatido deve ser maior que zero.");
    }

    @Test
    void fracaoDeCentavoEhRecusadaENaoArredondada() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.conferirValores(
                        new BigDecimal("450.00"), new BigDecimal("500.005")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor aceita no máximo dois decimais (centavos).");
    }

    // ----- abatimento -----

    @Test
    void exemploDoErsSaldoDe1500AbatendoReais500DeixaSaldoDe1000() {
        // Arrange: cinco parcelas de R$ 300,00 a vencer (saldo R$ 1.500,00); paga R$ 450,00 e
        // abate R$ 500,00 (ERS, RF12).
        List<ParcelaAbativel> parcelas = parcelasIguais(5, "300.00");

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("500.00"));

        // Assert: a última sai inteira (R$ 300,00); os R$ 200,00 restantes reduzem a quarta.
        assertThat(abatimento.parcelasExcluidas()).containsExactly(5L);
        assertThat(abatimento.reducao()).isEqualTo(new ReducaoDeParcela(4L, new BigDecimal("100.00")));
        assertThat(abatimento.saldoDevedorDepois()).isEqualTo("1000.00");
        assertThat(saldoDepoisDeAplicar(parcelas, abatimento)).isEqualTo("1000.00");
        assertThat(abatimento.zeraOSaldo()).isFalse();
    }

    @Test
    void exemploDaMaquinaDeEstadosQuatroParcelasExcluidasEAQuintaReduzida() {
        // Arrange: 15 parcelas de R$ 106,18 a vencer; abatimento de R$ 500,00
        // (maquinas-estado.md, seção 5).
        List<ParcelaAbativel> parcelas = parcelasIguais(15, "106.18");

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("500.00"));

        // Assert: quatro excluídas (R$ 424,72), da última para a primeira; a quinta de trás para
        // a frente reduzida em R$ 75,28.
        assertThat(abatimento.parcelasExcluidas()).containsExactly(15L, 14L, 13L, 12L);
        assertThat(abatimento.reducao()).isEqualTo(new ReducaoDeParcela(11L, new BigDecimal("30.90")));
        BigDecimal saldoAntes = new BigDecimal("1592.70");
        assertThat(saldoDepoisDeAplicar(parcelas, abatimento)).isEqualTo(saldoAntes.subtract(new BigDecimal("500.00")));
    }

    @Test
    void abatimentoQueFechaParcelasInteirasNaoReduzNenhuma() {
        // Arrange
        List<ParcelaAbativel> parcelas = parcelasIguais(3, "300.00");

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("600.00"));

        // Assert
        assertThat(abatimento.parcelasExcluidas()).containsExactly(3L, 2L);
        assertThat(abatimento.reducao()).isNull();
        assertThat(saldoDepoisDeAplicar(parcelas, abatimento)).isEqualTo("300.00");
    }

    @Test
    void abatimentoMenorQueAUltimaParcelaSoAReduz() {
        // Arrange
        List<ParcelaAbativel> parcelas = parcelasIguais(3, "300.00");

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("200.00"));

        // Assert: nenhuma parcela fecha; a última cai para R$ 100,00.
        assertThat(abatimento.parcelasExcluidas()).isEmpty();
        assertThat(abatimento.reducao()).isEqualTo(new ReducaoDeParcela(3L, new BigDecimal("100.00")));
        assertThat(saldoDepoisDeAplicar(parcelas, abatimento)).isEqualTo("700.00");
    }

    @Test
    void parcelasDeValoresDiferentesUmCentavoDeRestoReduzAPrimeira() {
        // Arrange: R$ 1.000,00 em 3x, com a diferença na primeira (ADR-005).
        List<ParcelaAbativel> parcelas = List.of(
                new ParcelaAbativel(1L, new BigDecimal("333.34")),
                new ParcelaAbativel(2L, new BigDecimal("333.33")),
                new ParcelaAbativel(3L, new BigDecimal("333.33")));

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("666.67"));

        // Assert
        assertThat(abatimento.parcelasExcluidas()).containsExactly(3L, 2L);
        assertThat(abatimento.reducao()).isEqualTo(new ReducaoDeParcela(1L, new BigDecimal("333.33")));
        assertThat(saldoDepoisDeAplicar(parcelas, abatimento)).isEqualTo("333.33");
    }

    @Test
    void abatimentoIgualAoSaldoExcluiTodasEZeraOSaldo() {
        // Arrange: quitação antecipada (modelo de dados, seção 3.8).
        List<ParcelaAbativel> parcelas = parcelasIguais(3, "300.00");

        // Act
        Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, new BigDecimal("900.00"));

        // Assert
        assertThat(abatimento.parcelasExcluidas()).containsExactly(3L, 2L, 1L);
        assertThat(abatimento.reducao()).isNull();
        assertThat(abatimento.saldoDevedorDepois()).isEqualByComparingTo("0.00");
        assertThat(abatimento.zeraOSaldo()).isTrue();
    }

    @Test
    void abatimentoMaiorQueOSaldoEhRecusado() {
        // Arrange
        List<ParcelaAbativel> parcelas = parcelasIguais(3, "300.00");

        // Act e Assert
        assertThatThrownBy(() -> RegrasDoAdiantamento.abater(parcelas, new BigDecimal("900.01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor abatido (R$ 900,01) é maior que o saldo devedor (R$ 900,00).");
    }

    @Test
    void semParcelasAVencerNaoHaOQueAbater() {
        assertThatThrownBy(() -> RegrasDoAdiantamento.abater(List.of(), new BigDecimal("1.00")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O valor abatido (R$ 1,00) é maior que o saldo devedor (R$ 0,00).");
    }

    @Test
    void oSaldoCaiExatamenteOValorAbatidoParaQualquerCentavo() {
        // Arrange: todos os valores de R$ 0,01 a R$ 318,54 sobre três parcelas de R$ 106,18.
        List<ParcelaAbativel> parcelas = parcelasIguais(3, "106.18");
        BigDecimal saldo = new BigDecimal("318.54");

        for (BigDecimal abatido = new BigDecimal("0.01");
                abatido.compareTo(saldo) <= 0;
                abatido = abatido.add(new BigDecimal("0.01"))) {
            // Act
            Abatimento abatimento = RegrasDoAdiantamento.abater(parcelas, abatido);

            // Assert
            assertThat(saldoDepoisDeAplicar(parcelas, abatimento))
                    .as("abatimento de %s", abatido)
                    .isEqualTo(saldo.subtract(abatido));
        }
    }

    // ----- auxiliares -----

    private static DadosDoAdiantamento adiantamento(String pago, String abatido) {
        return new DadosDoAdiantamento(MOTO, pago == null ? null : new BigDecimal(pago),
                abatido == null ? null : new BigDecimal(abatido), LocalDate.of(2026, 12, 10), null);
    }

    /** Parcelas 1 a {@code quantidade}, todas de {@code valor}; o id é o número da parcela. */
    private static List<ParcelaAbativel> parcelasIguais(int quantidade, String valor) {
        List<ParcelaAbativel> parcelas = new ArrayList<>();
        for (long numero = 1; numero <= quantidade; numero++) {
            parcelas.add(new ParcelaAbativel(numero, new BigDecimal(valor)));
        }
        return parcelas;
    }

    /**
     * Aplica o abatimento às parcelas, como o serviço fará no banco, e soma o que sobrou. Prova o
     * resultado sem confiar no {@code saldoDevedorDepois} que o próprio abatimento informa.
     */
    private static BigDecimal saldoDepoisDeAplicar(List<ParcelaAbativel> parcelas, Abatimento abatimento) {
        BigDecimal saldo = new BigDecimal("0.00");
        for (ParcelaAbativel parcela : parcelas) {
            if (abatimento.parcelasExcluidas().contains(parcela.lancamentoId())) {
                continue;
            }
            boolean reduzida = abatimento.reducao() != null
                    && abatimento.reducao().lancamentoId() == parcela.lancamentoId();
            saldo = saldo.add(reduzida ? abatimento.reducao().novoValor() : parcela.valor());
        }
        return saldo;
    }
}
