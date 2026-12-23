package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;

/**
 * Uma parcela que o adiantamento ainda pode abater: não excluída e com mês de referência
 * posterior ao do pagamento ({@code maquinas-estado.md}, seção 2).
 *
 * @param lancamentoId o lançamento da parcela
 * @param valor o valor atual da parcela, com escala 2
 */
record ParcelaAbativel(long lancamentoId, BigDecimal valor) {
}
