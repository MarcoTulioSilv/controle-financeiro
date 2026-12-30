package com.marcotulio.financeiro.lancamento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.marcotulio.financeiro.TesteDeIntegracao;
import org.assertj.core.api.ThrowingConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/**
 * Restrições da tabela {@code adiantamento_divida} ({@code docs/design/modelo-dados.md}, seção
 * 3.9) garantidas pelo próprio banco.
 *
 * <p>Como no {@code RestricoesDaDividaTest}, os testes gravam com SQL direto, sem passar pelas
 * entidades, para provar que a regra está no schema. {@code @Transactional} desfaz cada teste.
 */
@Transactional
class RestricoesDoAdiantamentoTest extends TesteDeIntegracao {

    @Autowired
    private JdbcClient jdbc;

    private long divida;
    private long pagamento;
    private long outroPagamento;

    @BeforeEach
    void cadastraUmaDividaEUmPagamento() {
        jdbc.sql("INSERT INTO destinatario (nome, marcacao_bot, %s) VALUES ('Visitante', '@vis', %s)"
                        .formatted(COLUNAS_C7, VALORES_C7))
                .update();
        long destinatario = ultimoIdGerado();
        jdbc.sql("INSERT INTO categoria (nome, tipo, %s) VALUES ('Categoria de teste', 'DESPESA', %s)"
                        .formatted(COLUNAS_C7, VALORES_C7))
                .update();
        long categoria = ultimoIdGerado();
        jdbc.sql("""
                        INSERT INTO divida (tipo, descricao, valor_total, quantidade_parcelas,
                                            destinatario_id, data_contratacao, status, %s)
                        VALUES ('FINANCIAMENTO', 'moto', '1800.00', 6, ?, '2026-10-10', 'ATIVA', %s)
                        """.formatted(COLUNAS_C7, VALORES_C7))
                .param(destinatario)
                .update();
        divida = ultimoIdGerado();
        pagamento = inserirLancamento(categoria, destinatario);
        outroPagamento = inserirLancamento(categoria, destinatario);
    }

    @Test
    void aceitaUmAdiantamentoAplicado() {
        // Act
        long adiantamento = inserirAdiantamento(divida, pagamento, "500.00", "APLICADO");

        // Assert
        String gravado = jdbc.sql("SELECT valor_abatido, status FROM adiantamento_divida WHERE id = ?")
                .param(adiantamento)
                .query((rs, linha) -> rs.getBigDecimal(1) + "|" + rs.getString(2))
                .single();
        assertThat(gravado).isEqualTo("500.00|APLICADO");
    }

    @Test
    void valorAbatidoPrecisaSerPositivo() {
        // Act e Assert
        assertThatThrownBy(() -> inserirAdiantamento(divida, pagamento, "0.00", "APLICADO"))
                .satisfies(violou("ck_adiantamento_divida_valor_abatido_positivo"));
    }

    @Test
    void statusSoAceitaPendenteAplicadoOuDescartado() {
        // Arrange: os três estados da máquina (maquinas-estado.md, seção 5) são aceitos.
        inserirAdiantamento(divida, pagamento, "500.00", "PENDENTE");
        jdbc.sql("DELETE FROM adiantamento_divida").update();
        inserirAdiantamento(divida, pagamento, "500.00", "DESCARTADO");
        jdbc.sql("DELETE FROM adiantamento_divida").update();
        inserirAdiantamento(divida, pagamento, "500.00", "APLICADO");

        // Act e Assert
        assertThatThrownBy(() -> inserirAdiantamento(divida, outroPagamento, "500.00", "QUITADO"))
                .satisfies(violou("ck_adiantamento_divida_status"));
    }

    @Test
    void umLancamentoEhOPagamentoDeNoMaximoUmAdiantamento() {
        // Arrange
        inserirAdiantamento(divida, pagamento, "500.00", "APLICADO");

        // Act e Assert
        assertThatThrownBy(() -> inserirAdiantamento(divida, pagamento, "100.00", "APLICADO"))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uk_adiantamento_divida_lancamento");
    }

    @Test
    void exigeDividaELancamentoExistentes() {
        // Act e Assert
        assertThatThrownBy(() -> inserirAdiantamento(-1L, pagamento, "500.00", "APLICADO"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> inserirAdiantamento(divida, -1L, "500.00", "APLICADO"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void valorPagoNaoEhGravadoNoAdiantamento() {
        // Act: o valor pago é o do lançamento do pagamento (modelo de dados, seção 3.9).
        var colunas = jdbc.sql("""
                        SELECT column_name FROM information_schema.columns
                         WHERE table_schema = DATABASE() AND table_name = 'adiantamento_divida'
                        """)
                .query(String.class)
                .list();

        // Assert
        assertThat(colunas).isNotEmpty().noneMatch(coluna -> coluna.toLowerCase().contains("pago"));
    }

    @Test
    void adiantamentoUsaUtf8mb4ComCollationQueIgnoraAcentos() {
        // Act
        String collation = jdbc.sql("""
                        SELECT table_collation FROM information_schema.tables
                         WHERE table_schema = DATABASE() AND table_name = 'adiantamento_divida'
                        """)
                .query(String.class)
                .single();

        // Assert
        assertThat(collation).isEqualTo("utf8mb4_0900_ai_ci");
    }

    // ----- auxiliares -----

    /** Ver o {@code RestricoesDoLancamentoTest}: o erro de {@code CHECK} é conferido pelo nome. */
    private static ThrowingConsumer<Throwable> violou(String restricao) {
        return erro -> assertThat(erro)
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("Check constraint '" + restricao + "' is violated");
    }

    private long inserirAdiantamento(long dividaId, long lancamentoId, String valorAbatido, String status) {
        jdbc.sql("""
                        INSERT INTO adiantamento_divida (divida_id, lancamento_id, valor_abatido, status, %s)
                        VALUES (?, ?, ?, ?, %s)
                        """.formatted(COLUNAS_C7, VALORES_C7))
                .params(dividaId, lancamentoId, valorAbatido, status)
                .update();
        return ultimoIdGerado();
    }

    /** O pagamento de R$ 450,00 do exemplo do ERS (RF12). */
    private long inserirLancamento(long categoria, long destinatario) {
        jdbc.sql("""
                        INSERT INTO lancamento (tipo, valor, descricao, categoria_id, destinatario_id,
                                                data_compra, mes_referencia, origem, %s)
                        VALUES ('DESPESA', '450.00', 'Adiantamento moto', ?, ?, '2026-12-10', '2026-12-01',
                                'WEB', %s)
                        """.formatted(COLUNAS_C7, VALORES_C7))
                .params(categoria, destinatario)
                .update();
        return ultimoIdGerado();
    }

    private long ultimoIdGerado() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    /** Colunas padrão de auditoria e versão (C7), que todo INSERT precisa preencher. */
    private static final String COLUNAS_C7 =
            "criado_em, criado_por, atualizado_em, atualizado_por, versao";

    private static final String VALORES_C7 =
            "UTC_TIMESTAMP(3), 'teste', UTC_TIMESTAMP(3), 'teste', 0";
}
