package com.marcotulio.financeiro.cartao;

/**
 * Situação de uma fatura ({@code docs/design/maquinas-estado.md}, seção 1).
 *
 * <p>No MVP 1 toda fatura nasce e permanece {@code ABERTA}: as transições para os demais estados
 * só chegam com a revisão de fatura (RF15). Os quatro estados já estão aqui porque o banco os
 * aceita, e o adiantamento de dívida precisa reconhecer uma fatura travada (RN06).
 */
public enum StatusFatura {
    ABERTA,
    EM_REVISAO,
    CONFERIDA,
    PAGA;

    /** RN06: as compras de uma fatura conferida ou paga não podem ser alteradas. */
    public boolean travaAsCompras() {
        return this == CONFERIDA || this == PAGA;
    }
}
