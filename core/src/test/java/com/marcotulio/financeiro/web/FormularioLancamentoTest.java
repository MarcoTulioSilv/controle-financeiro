package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.marcotulio.financeiro.lancamento.DadosDaDivida;
import com.marcotulio.financeiro.lancamento.DadosDoLancamento;
import com.marcotulio.financeiro.lancamento.LancamentoRegistrado;
import com.marcotulio.financeiro.lancamento.OrigemLancamento;
import com.marcotulio.financeiro.lancamento.TipoDivida;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** O formulário da tela de lançamentos: do que foi digitado aos dados que os serviços recebem. */
class FormularioLancamentoTest {

    private static final LocalDate DIA_10_DE_OUTUBRO = LocalDate.of(2026, 10, 10);

    /** R$ 1.234,56 de mercado, para a casa (id 3), na categoria 7, em 10/10/2026. */
    private static FormularioLancamento mercado() {
        FormularioLancamento formulario = new FormularioLancamento();
        formulario.setTipo(TipoLancamento.DESPESA);
        formulario.setValor("1.234,56");
        formulario.setDescricao("Mercado");
        formulario.setCategoriaId(7L);
        formulario.setDestinatarioId(3L);
        formulario.setDataCompra(DIA_10_DE_OUTUBRO);
        return formulario;
    }

    private static LancamentoRegistrado registrado(Long cartaoId, Long faturaId, YearMonth mesReferencia) {
        return new LancamentoRegistrado(1L, TipoLancamento.DESPESA, new BigDecimal("1234.56"), "Mercado",
                7L, 3L, DIA_10_DE_OUTUBRO, mesReferencia, cartaoId, faturaId, OrigemLancamento.WEB, null, null);
    }

    // ----- formulário novo -----

    @Test
    void formularioNovoVemComADataDeHojeESemParaQuem() {
        // Act
        FormularioLancamento formulario = FormularioLancamento.novo(DIA_10_DE_OUTUBRO);

        // Assert: o "para quem" nunca vem escolhido (RF13).
        assertThat(formulario.getDataCompra()).isEqualTo(DIA_10_DE_OUTUBRO);
        assertThat(formulario.getTipo()).isEqualTo(TipoLancamento.DESPESA);
        assertThat(formulario.getDestinatarioId()).isNull();
    }

    // ----- lançamento avulso -----

    @Test
    void converteOValorDigitadoNoFormatoBrasileiro() {
        // Act
        DadosDoLancamento dados = mercado().paraLancamento();

        // Assert
        assertThat(dados.valor()).isEqualTo(new BigDecimal("1234.56"));
        assertThat(dados.tipo()).isEqualTo(TipoLancamento.DESPESA);
        assertThat(dados.descricao()).isEqualTo("Mercado");
        assertThat(dados.categoriaId()).isEqualTo(7L);
        assertThat(dados.destinatarioId()).isEqualTo(3L);
        assertThat(dados.dataCompra()).isEqualTo(DIA_10_DE_OUTUBRO);
        assertThat(dados.cartaoId()).isNull();
        assertThat(dados.mesReferenciaInformado()).isNull();
    }

    @Test
    void levaOMesDeReferenciaInformadoAMao() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setMesReferencia(YearMonth.of(2026, 12));

        // Act
        DadosDoLancamento dados = formulario.paraLancamento();

        // Assert
        assertThat(dados.mesReferenciaInformado()).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void recusaValorForaDoFormato() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setValor("12.50");

        // Act e Assert
        assertThatThrownBy(formulario::paraLancamento)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Valor inválido");
    }

    // ----- compra parcelada -----

    @Test
    void soEhParceladoQuandoAsParcelasSaoInformadas() {
        // Arrange
        FormularioLancamento parcelado = mercado();
        parcelado.setParcelas(3);

        // Act e Assert
        assertThat(mercado().ehParcelado()).isFalse();
        assertThat(parcelado.ehParcelado()).isTrue();
    }

    @Test
    void parceladoNoCartaoViraParcelamentoDeCartaoPeloValorTotal() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setCartaoId(5L);
        formulario.setParcelas(3);

        // Act
        DadosDaDivida divida = formulario.paraDivida();

        // Assert: no formulário o valor digitado é o total da compra (ADR-005).
        assertThat(divida.tipo()).isEqualTo(TipoDivida.PARCELAMENTO_CARTAO);
        assertThat(divida.valorTotal()).isEqualTo(new BigDecimal("1234.56"));
        assertThat(divida.valorParcela()).isNull();
        assertThat(divida.quantidadeParcelas()).isEqualTo(3);
        assertThat(divida.descricao()).isEqualTo("Mercado");
        assertThat(divida.destinatarioId()).isEqualTo(3L);
        assertThat(divida.dataContratacao()).isEqualTo(DIA_10_DE_OUTUBRO);
        assertThat(divida.cartaoId()).isEqualTo(5L);
    }

    @Test
    void parceladoSemCartaoViraFinanciamento() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setParcelas(10);

        // Act
        DadosDaDivida divida = formulario.paraDivida();

        // Assert
        assertThat(divida.tipo()).isEqualTo(TipoDivida.FINANCIAMENTO);
        assertThat(divida.cartaoId()).isNull();
    }

    @Test
    void recusaReceitaParcelada() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setTipo(TipoLancamento.RECEITA);
        formulario.setParcelas(3);

        // Act e Assert
        assertThatThrownBy(formulario::paraDivida)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Só despesas podem ser parceladas.");
    }

    @Test
    void recusaParceladoSemTipo() {
        // Arrange
        FormularioLancamento formulario = mercado();
        formulario.setTipo(null);
        formulario.setParcelas(3);

        // Act e Assert
        assertThatThrownBy(formulario::paraDivida)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe se é receita ou despesa.");
    }

    @Test
    void recusaMesDeReferenciaInformadoNumaCompraParcelada() {
        // Arrange: cada parcela tem o seu mês, calculado a partir da primeira (RF12).
        FormularioLancamento formulario = mercado();
        formulario.setParcelas(3);
        formulario.setMesReferencia(YearMonth.of(2026, 12));

        // Act e Assert
        assertThatThrownBy(formulario::paraDivida)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Numa compra parcelada o mês de referência é calculado: deixe-o em branco.");
    }

    // ----- edição -----

    @Test
    void edicaoMostraOValorNoFormatoBrasileiro() {
        // Act
        FormularioLancamento formulario = FormularioLancamento.paraEditar(registrado(null, null, YearMonth.of(2026, 10)));

        // Assert
        assertThat(formulario.getValor()).isEqualTo("1.234,56");
        assertThat(formulario.getTipo()).isEqualTo(TipoLancamento.DESPESA);
        assertThat(formulario.getDescricao()).isEqualTo("Mercado");
        assertThat(formulario.getCategoriaId()).isEqualTo(7L);
        assertThat(formulario.getDestinatarioId()).isEqualTo(3L);
        assertThat(formulario.getDataCompra()).isEqualTo(DIA_10_DE_OUTUBRO);
    }

    @Test
    void edicaoDeixaEmBrancoOMesCalculadoSemCartao() {
        // Act: o mês é o da compra, então foi calculado e deve continuar sendo.
        FormularioLancamento formulario = FormularioLancamento.paraEditar(registrado(null, null, YearMonth.of(2026, 10)));

        // Assert
        assertThat(formulario.getMesReferencia()).isNull();
    }

    @Test
    void edicaoMostraOMesInformadoAMaoSemCartao() {
        // Act
        FormularioLancamento formulario = FormularioLancamento.paraEditar(registrado(null, null, YearMonth.of(2026, 12)));

        // Assert
        assertThat(formulario.getMesReferencia()).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void edicaoDeixaEmBrancoOMesDaFaturaNoCartao() {
        // Act: ligado à fatura, o mês é o dela (RF14).
        FormularioLancamento formulario = FormularioLancamento.paraEditar(registrado(5L, 9L, YearMonth.of(2026, 11)));

        // Assert
        assertThat(formulario.getCartaoId()).isEqualTo(5L);
        assertThat(formulario.getMesReferencia()).isNull();
    }

    @Test
    void edicaoMostraOMesInformadoAMaoNoCartao() {
        // Act: no cartão e sem fatura, o mês foi informado à mão e difere do da fatura.
        FormularioLancamento formulario = FormularioLancamento.paraEditar(registrado(5L, null, YearMonth.of(2027, 1)));

        // Assert
        assertThat(formulario.getMesReferencia()).isEqualTo(YearMonth.of(2027, 1));
    }
}
