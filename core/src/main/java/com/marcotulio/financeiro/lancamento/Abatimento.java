package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;
import java.util.List;

/**
 * O efeito de um abatimento sobre as parcelas, calculado pelas {@link RegrasDoAdiantamento} e
 * aplicado pelo {@link ServicoAdiantamentos}.
 *
 * @param parcelasExcluidas os lançamentos das parcelas que saem inteiras (exclusão lógica), da
 *     última para a primeira
 * @param reducao a parcela reduzida pelo que sobrou, ou {@code null} se o valor abatido fechou
 *     só parcelas inteiras
 * @param saldoDevedorDepois o saldo das parcelas abatíveis depois do abatimento
 */
record Abatimento(List<Long> parcelasExcluidas, ReducaoDeParcela reducao, BigDecimal saldoDevedorDepois) {

    Abatimento {
        parcelasExcluidas = List.copyOf(parcelasExcluidas);
    }

    /** O valor abatido era todo o saldo devedor: é a quitação antecipada (modelo de dados, 3.8). */
    boolean zeraOSaldo() {
        return saldoDevedorDepois.signum() == 0;
    }
}
