package com.marcotulio.financeiro.web;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;

/**
 * Compara nomes vindos da planilha ignorando acentos e maiúsculas, como o banco faz com a
 * collation {@code utf8mb4_0900_ai_ci} (convenção C3): "alimentacao" e "Alimentação" são o mesmo
 * nome.
 *
 * <p>Um {@link Collator} compara textos pelas regras de um idioma. Na força {@code PRIMARY}, só a
 * letra-base conta: "a", "á" e "A" empatam. É mais seguro do que mudar a caixa do texto com
 * {@code toLowerCase}, cujo resultado depende do idioma (no turco, "I" minúsculo não é "i").
 */
final class ComparacaoDeNomes {

    private static final Collator COLLATOR = Collator.getInstance(Locale.of("pt", "BR"));

    static {
        COLLATOR.setStrength(Collator.PRIMARY);
    }

    private ComparacaoDeNomes() {
    }

    /*
     * Uma instância só atende várias requisições ao mesmo tempo porque o compare do
     * RuleBasedCollator (o Collator do Java para o português) é synchronized.
     */
    static boolean iguais(String um, String outro) {
        return COLLATOR.compare(um, outro) == 0;
    }

    /** Ordem alfabética do português, com acentos e maiúsculas empatando. */
    static Comparator<String> ordemAlfabetica() {
        return COLLATOR::compare;
    }
}
