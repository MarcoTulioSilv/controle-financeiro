package com.marcotulio.financeiro.compartilhado;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Leitura e escrita de valores em reais no formato brasileiro ({@code 1.234,56}), ADR-005. */
class ValorEmReaisTest {

    // ----- leitura -----

    @ParameterizedTest(name = "\"{0}\" vira {1}")
    @CsvSource(delimiter = ';', value = {
        "1.234,56;     1234.56",
        "1234,56;      1234.56",
        "1.234.567,89; 1234567.89",
        "150;          150",
        "150,5;        150.5",
        "0,01;         0.01",
        "1.234;        1234",
    })
    void leValoresNoFormatoBrasileiro(String texto, String esperado) {
        // Act
        BigDecimal valor = ValorEmReais.ler(texto);

        // Assert: compareTo ignora a escala (150 e 150.00 são o mesmo valor).
        assertThat(valor).isEqualByComparingTo(new BigDecimal(esperado));
    }

    @Test
    void ignoraEspacosNasPontas() {
        // Act
        BigDecimal valor = ValorEmReais.ler("  12,30 ");

        // Assert
        assertThat(valor).isEqualTo(new BigDecimal("12.30"));
    }

    @Test
    void preservaAsCasasDecimaisDigitadasParaAsRegrasDoLancamentoConferirem() {
        // Act: três decimais não são arredondados aqui; quem recusa é a regra do lançamento.
        BigDecimal valor = ValorEmReais.ler("10,005");

        // Assert
        assertThat(valor).isEqualTo(new BigDecimal("10.005"));
    }

    @ParameterizedTest(name = "\"{0}\" é recusado")
    @ValueSource(strings = {"12.50", "1,234.56", "1.23,00", "abc", "-10,00", "10,", ",50", "R$ 10,00", "1 000,00"})
    void recusaTextoForaDoFormato(String texto) {
        // Act e Assert
        assertThatThrownBy(() -> ValorEmReais.ler(texto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Valor inválido: use o formato 1.234,56 (vírgula antes dos centavos).");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void pedeOValorQuandoNadaFoiDigitado(String texto) {
        // Act e Assert
        assertThatThrownBy(() -> ValorEmReais.ler(texto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Informe o valor.");
    }

    // ----- escrita -----

    @ParameterizedTest(name = "{0} vira \"{1}\"")
    @CsvSource(delimiter = ';', value = {
        "1234.56;    1.234,56",
        "0.50;       0,50",
        "1234567.89; 1.234.567,89",
        "150;        150,00",
    })
    void formataNoPadraoBrasileiroComDuasCasas(String valor, String esperado) {
        // Act
        String texto = ValorEmReais.formatar(new BigDecimal(valor));

        // Assert
        assertThat(texto).isEqualTo(esperado);
    }

    @Test
    void oTextoFormatadoPodeSerLidoDeVolta() {
        // Arrange
        BigDecimal original = new BigDecimal("98765.43");

        // Act
        BigDecimal relido = ValorEmReais.ler(ValorEmReais.formatar(original));

        // Assert
        assertThat(relido).isEqualTo(original);
    }
}
