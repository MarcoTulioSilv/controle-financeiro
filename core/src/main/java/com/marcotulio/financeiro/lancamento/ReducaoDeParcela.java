package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;

/**
 * A parcela que o abatimento não fechou inteira: o valor dela cai para {@code novoValor}, sempre
 * maior que zero.
 */
record ReducaoDeParcela(long lancamentoId, BigDecimal novoValor) {
}
