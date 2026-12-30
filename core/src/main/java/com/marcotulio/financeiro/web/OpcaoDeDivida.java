package com.marcotulio.financeiro.web;

/**
 * Uma dívida ativa como aparece na escolha do formulário de adiantamento.
 *
 * @param rotulo a descrição e o "para quem" ({@code moto · Ana})
 */
record OpcaoDeDivida(long id, String rotulo) {
}
