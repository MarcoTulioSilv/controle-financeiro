package com.marcotulio.financeiro.lancamento;

/**
 * A situação de um adiantamento de dívida ({@code docs/design/maquinas-estado.md}, seção 5).
 *
 * <p>O banco também aceita {@code PENDENTE} e {@code DESCARTADO}, usados pelo bot no MVP 2. No
 * MVP 1 o adiantamento só é registrado pela web, onde já nasce aplicado. Como no
 * {@link OrigemLancamento}, deixar os outros valores fora do {@code enum} impede, já na
 * compilação, um adiantamento pendente sem o fluxo de confirmação.
 */
public enum StatusAdiantamento {
    APLICADO
}
