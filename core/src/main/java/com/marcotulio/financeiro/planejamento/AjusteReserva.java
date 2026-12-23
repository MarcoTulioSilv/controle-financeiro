package com.marcotulio.financeiro.planejamento;

import com.marcotulio.financeiro.compartilhado.EntidadeAuditavel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ajuste manual da reserva (RF18). A reserva não é gravada: é a soma dos ajustes e dos resultados
 * dos meses, calculada pela visão {@code visao_reserva_mensal}.
 */
@Entity
@Table(name = "ajuste_reserva")
class AjusteReserva extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** O ajuste conta na reserva do mês desta data. */
    @Column(nullable = false)
    private LocalDate data;

    /** Diferente de zero e com escala 2; pode ser negativo (exceção à convenção C4). */
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false, length = 200)
    private String motivo;

    protected AjusteReserva() {
        // exigido pelo JPA
    }

    AjusteReserva(LocalDate data, BigDecimal valor, String motivo) {
        this.data = data;
        this.valor = valor;
        this.motivo = motivo;
    }
}
