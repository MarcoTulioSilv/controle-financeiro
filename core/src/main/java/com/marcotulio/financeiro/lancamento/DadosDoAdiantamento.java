package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * O que quem registra um adiantamento de dívida informa (RF12), do jeito que chegou: o
 * {@link ServicoAdiantamentos} confere tudo antes de gravar.
 *
 * <p>Exemplo do ERS: paga R$ 450,00 e o credor abate R$ 500,00 da dívida (R$ 50,00 de desconto).
 *
 * @param dividaId a dívida ativa que recebe o adiantamento
 * @param valorPago o que saiu do bolso: vira um lançamento na categoria Dívidas
 * @param valorAbatido o que sai do saldo devedor; maior ou igual ao valor pago
 * @param dataPagamento a data do pagamento, que decide o mês de referência (RF01)
 * @param cartaoId opcional; com cartão, o pagamento entra na fatura do cartão (RF14)
 */
public record DadosDoAdiantamento(
        Long dividaId,
        BigDecimal valorPago,
        BigDecimal valorAbatido,
        LocalDate dataPagamento,
        Long cartaoId) {
}
