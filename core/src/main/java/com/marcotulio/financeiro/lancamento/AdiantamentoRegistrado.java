package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;

/**
 * Um adiantamento gravado, como os outros módulos o enxergam: só os dados, sem a entidade JPA (M5).
 *
 * @param pagamento o lançamento do valor pago, na categoria Dívidas
 * @param valorAbatido o que saiu do saldo devedor
 * @param dividaQuitada {@code true} quando o adiantamento abateu todo o saldo (quitação antecipada)
 */
public record AdiantamentoRegistrado(
        long id,
        long dividaId,
        LancamentoRegistrado pagamento,
        BigDecimal valorAbatido,
        StatusAdiantamento status,
        boolean dividaQuitada) {
}
