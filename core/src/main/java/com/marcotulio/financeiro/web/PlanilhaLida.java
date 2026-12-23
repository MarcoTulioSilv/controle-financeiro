package com.marcotulio.financeiro.web;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * O conteúdo de um arquivo mensal da planilha, já fora do formato do Excel (RF11).
 *
 * <p>É {@link Serializable} porque fica guardado na sessão do usuário entre a prévia e a
 * gravação. O arquivo em si nunca é guardado: só estes dados, em memória.
 *
 * @param saldoInicial o {@code Resumo!L8}, com escala 2; {@code null} se a célula estiver vazia ou
 *     inválida
 * @param problemaNoSaldoInicial {@code null} se o saldo estiver vazio ou for um número
 */
record PlanilhaLida(
        String nomeDoArquivo,
        BigDecimal saldoInicial,
        String problemaNoSaldoInicial,
        List<LinhaDaPlanilha> linhas) implements Serializable {

    PlanilhaLida {
        linhas = List.copyOf(linhas);
    }
}
