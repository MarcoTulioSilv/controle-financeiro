package com.marcotulio.financeiro.lancamento;

/**
 * A situação de uma dívida ({@code docs/design/maquinas-estado.md}, seção 2).
 *
 * <p>No MVP 1 a dívida só fica {@code QUITADA} pela quitação antecipada: o adiantamento que abate
 * todo o saldo devedor (T16). A quitação pelo agendador, no mês da última parcela, chega depois.
 */
public enum StatusDivida {
    ATIVA,
    QUITADA
}
