package com.marcotulio.financeiro.compartilhado;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Converte valores em reais entre o texto no formato brasileiro ({@code 1.234,56}) e
 * {@link BigDecimal} (ADR-005).
 *
 * <p>O ponto só é aceito como separador de milhar, em grupos de três dígitos. Assim
 * {@code 12.50} é recusado, em vez de virar R$ 1.250,00 ou R$ 12,50 por adivinhação: um valor
 * ambíguo nunca é gravado em silêncio.
 *
 * <p>Esta classe só cuida do formato. Se o valor é positivo e tem no máximo dois decimais, quem
 * decide são as regras de quem o usa (por exemplo, as do lançamento).
 */
public final class ValorEmReais {

    /**
     * Com separador de milhar ({@code 1.234.567,89}) ou sem ({@code 1234567,89}); a vírgula e os
     * decimais são opcionais. Sem sinal: valores são sempre positivos (C4).
     */
    private static final Pattern FORMATO_BRASILEIRO =
            Pattern.compile("[0-9]{1,3}(\\.[0-9]{3})+(,[0-9]+)?|[0-9]+(,[0-9]+)?");

    private static final Locale PORTUGUES_DO_BRASIL = Locale.of("pt", "BR");

    private ValorEmReais() {
    }

    /**
     * Lê o valor digitado. O {@link BigDecimal} é construído a partir do texto, nunca de um
     * {@code double}, e mantém as casas decimais digitadas.
     *
     * @throws IllegalArgumentException com a mensagem para o usuário, se o texto estiver vazio ou
     *     fora do formato
     */
    public static BigDecimal ler(String texto) {
        if (texto == null || texto.isBlank()) {
            throw new IllegalArgumentException("Informe o valor.");
        }
        String semEspacos = texto.strip();
        if (!FORMATO_BRASILEIRO.matcher(semEspacos).matches()) {
            throw new IllegalArgumentException(
                    "Valor inválido: use o formato 1.234,56 (vírgula antes dos centavos).");
        }
        // "1.234,56" → "1234.56", o formato que o construtor do BigDecimal entende.
        return new BigDecimal(semEspacos.replace(".", "").replace(',', '.'));
    }

    /** Escreve o valor com separador de milhar e duas casas decimais: {@code 1.234,56}. */
    public static String formatar(BigDecimal valor) {
        // O DecimalFormat não é seguro para uso em várias threads ao mesmo tempo: um por chamada.
        DecimalFormat formato = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(PORTUGUES_DO_BRASIL));
        return formato.format(valor);
    }
}
