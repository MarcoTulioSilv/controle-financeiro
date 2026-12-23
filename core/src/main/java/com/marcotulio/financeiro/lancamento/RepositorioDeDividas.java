package com.marcotulio.financeiro.lancamento;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Acesso ao banco das dívidas. Como o dos lançamentos, estende {@link Repository} para não
 * oferecer exclusão: só o que está declarado aqui existe.
 */
interface RepositorioDeDividas extends Repository<Divida, Long> {

    Divida save(Divida divida);

    boolean existsById(Long id);

    List<Divida> findByStatusOrderByDescricaoAscIdAsc(StatusDivida status);

    /**
     * A dívida com {@code SELECT ... FOR UPDATE}: a linha fica travada até o fim da transação.
     * Dois adiantamentos da mesma dívida ao mesmo tempo esperam um pelo outro, e o segundo
     * calcula o saldo devedor já com o abatimento do primeiro.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Divida d where d.id = :id")
    Optional<Divida> buscarParaAlterar(Long id);
}
