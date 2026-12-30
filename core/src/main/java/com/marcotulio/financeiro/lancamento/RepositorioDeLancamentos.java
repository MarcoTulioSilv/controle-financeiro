package com.marcotulio.financeiro.lancamento;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * Acesso ao banco dos lançamentos.
 *
 * <p>Estende {@link Repository} (e não {@code JpaRepository}, que traria {@code delete} pronto):
 * no MVP 1 não há exclusão de lançamentos, e depois dele a exclusão será lógica (ADR-006), sempre
 * com a validação cruzada (RF10).
 */
interface RepositorioDeLancamentos extends Repository<Lancamento, Long> {

    Lancamento save(Lancamento lancamento);

    Optional<Lancamento> findById(Long id);

    /**
     * Os lançamentos do mês de referência {@code mes} (o dia 1 do mês), em ordem de data da
     * compra, sem os excluídos logicamente ({@code excluido_em} preenchido).
     */
    @Query(value = """
            SELECT *
              FROM lancamento
             WHERE mes_referencia = :mes
               AND excluido_em IS NULL
             ORDER BY data_compra, id
            """, nativeQuery = true)
    List<Lancamento> listarDoMes(LocalDate mes);

    /**
     * A soma das parcelas da dívida com mês de referência posterior a {@code mes} (o dia 1 de um
     * mês de referência). É o saldo devedor ({@code docs/design/maquinas-estado.md}, seção 2).
     *
     * <p>As parcelas excluídas logicamente por um adiantamento (RF12) não entram no saldo.
     */
    @Query(value = """
            SELECT COALESCE(SUM(valor), 0)
              FROM lancamento
             WHERE divida_id = :dividaId
               AND mes_referencia > :mes
               AND excluido_em IS NULL
            """, nativeQuery = true)
    BigDecimal somarParcelasPosterioresA(long dividaId, LocalDate mes);

    /**
     * As parcelas que entram no saldo devedor acima, em ordem de número, travadas com
     * {@code FOR UPDATE} até o fim da transação: são as que um adiantamento pode abater.
     */
    @Query(value = """
            SELECT *
              FROM lancamento
             WHERE divida_id = :dividaId
               AND mes_referencia > :mes
               AND excluido_em IS NULL
             ORDER BY numero_parcela
               FOR UPDATE
            """, nativeQuery = true)
    List<Lancamento> travarParcelasPosterioresA(long dividaId, LocalDate mes);
}
