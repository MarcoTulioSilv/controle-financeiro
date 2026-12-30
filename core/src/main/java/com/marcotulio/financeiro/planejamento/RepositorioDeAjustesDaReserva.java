package com.marcotulio.financeiro.planejamento;

import org.springframework.data.repository.Repository;

/** Acesso ao banco dos ajustes da reserva. Sem exclusão: só o que está declarado aqui existe. */
interface RepositorioDeAjustesDaReserva extends Repository<AjusteReserva, Long> {

    AjusteReserva save(AjusteReserva ajuste);

    /** Consulta derivada do nome: {@code ... WHERE motivo LIKE 'inicio%'}. */
    boolean existsByMotivoStartingWith(String inicio);
}
