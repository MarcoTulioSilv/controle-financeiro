package com.marcotulio.financeiro.lancamento;

/**
 * Uma dívida ativa como aparece na escolha do adiantamento: só o que identifica a dívida, sem
 * as parcelas.
 *
 * @param destinatarioId o "para quem" (RF13) da dívida
 */
public record DividaAtiva(long id, String descricao, long destinatarioId) {
}
