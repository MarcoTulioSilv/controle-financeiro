package com.marcotulio.financeiro.web;

/**
 * Um lançamento como aparece na lista do mês: textos prontos para a página, com os nomes no
 * lugar dos ids.
 *
 * @param data o dia e o mês da compra ({@code 10/10})
 * @param cartao o nome do cartão, ou {@code null} se a compra não foi no cartão
 * @param valor no formato brasileiro, sem o sinal ({@code 1.234,56})
 * @param editavel {@code false} nas parcelas de dívida, que não são editadas como lançamento avulso
 */
record LinhaDaLista(
        long id,
        String data,
        String descricao,
        String categoria,
        String paraQuem,
        String cartao,
        String valor,
        boolean receita,
        boolean editavel) {
}
