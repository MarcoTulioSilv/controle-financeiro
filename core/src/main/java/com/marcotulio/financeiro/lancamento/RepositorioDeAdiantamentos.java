package com.marcotulio.financeiro.lancamento;

import org.springframework.data.repository.Repository;

/** Acesso ao banco dos adiantamentos de dívida. Sem exclusão: só o que está declarado aqui existe. */
interface RepositorioDeAdiantamentos extends Repository<AdiantamentoDivida, Long> {

    AdiantamentoDivida save(AdiantamentoDivida adiantamento);
}
