package com.marcotulio.financeiro.lancamento;

import com.marcotulio.financeiro.compartilhado.EntidadeAuditavel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * Um adiantamento de dívida (RF12; modelo de dados, seção 3.9): liga a dívida ao lançamento do
 * pagamento e guarda o valor abatido.
 *
 * <p>O valor pago não é um campo: é o valor do lançamento do pagamento. O desconto (abatido −
 * pago) é calculado quando for preciso.
 */
@Entity
@Table(name = "adiantamento_divida")
class AdiantamentoDivida extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "divida_id", nullable = false, updatable = false)
    private Long dividaId;

    /** O lançamento do pagamento. */
    @Column(name = "lancamento_id", nullable = false, updatable = false)
    private Long lancamentoId;

    @Column(name = "valor_abatido", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorAbatido;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private StatusAdiantamento status;

    protected AdiantamentoDivida() {
        // exigido pelo JPA
    }

    /** Registrado pela web, o adiantamento já nasce aplicado ({@code maquinas-estado.md}, seção 5). */
    AdiantamentoDivida(long dividaId, long lancamentoId, BigDecimal valorAbatido) {
        this.dividaId = dividaId;
        this.lancamentoId = lancamentoId;
        this.valorAbatido = valorAbatido;
        this.status = StatusAdiantamento.APLICADO;
    }

    AdiantamentoRegistrado paraConsulta(LancamentoRegistrado pagamento, boolean dividaQuitada) {
        return new AdiantamentoRegistrado(id, dividaId, pagamento, valorAbatido, status, dividaQuitada);
    }
}
