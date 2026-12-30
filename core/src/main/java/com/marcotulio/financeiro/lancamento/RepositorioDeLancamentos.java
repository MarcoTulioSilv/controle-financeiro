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
     * compra. SQL nativo pelo mesmo motivo da soma abaixo: os excluídos logicamente
     * ({@code excluido_em}, que a entidade não mapeia) ficam de fora.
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
     * <p>SQL nativo porque a entidade não mapeia {@code excluido_em} (sem uso no MVP 1), e as
     * parcelas excluídas logicamente pelo adiantamento (T16) não podem entrar no saldo.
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
     * Os meses de referência que já têm lançamentos importados da planilha, no formato
     * {@code 2026-10}. O texto evita depender de como o driver converte uma coluna {@code DATE}.
     */
    @Query(value = """
            SELECT DISTINCT DATE_FORMAT(mes_referencia, '%Y-%m')
              FROM lancamento
             WHERE origem = 'IMPORTACAO'
               AND excluido_em IS NULL
            """, nativeQuery = true)
    List<String> listarMesesComLancamentosImportados();
}
