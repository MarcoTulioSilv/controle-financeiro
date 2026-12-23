package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Uma linha de lançamento da aba {@code Transações}, do jeito que estava na planilha (RF11).
 *
 * @param numeroDaLinha o número da linha na planilha (a primeira de dados é a 5)
 * @param tipo vem do bloco: Despesas → despesa; Renda → receita (ERS, Apêndice C.2)
 * @param data {@code null} se a célula estiver vazia ou não for uma data
 * @param valor positivo e com escala 2, ou {@code null} se a célula não tiver um valor válido
 * @param categoria o nome da categoria na planilha, com a pessoa no sufixo, se houver ("Moto MT")
 * @param problemas o que impede a linha de ser importada como está (data ou valor inválidos)
 */
record LinhaDaPlanilha(
        int numeroDaLinha,
        TipoLancamento tipo,
        LocalDate data,
        BigDecimal valor,
        String descricao,
        String categoria,
        List<String> problemas) implements Serializable {

    LinhaDaPlanilha {
        problemas = List.copyOf(problemas);
    }
}
