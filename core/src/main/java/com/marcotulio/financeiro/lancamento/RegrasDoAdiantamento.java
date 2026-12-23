package com.marcotulio.financeiro.lancamento;

import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * As regras do adiantamento de dívida que não dependem do banco (RF12, ADR-005,
 * {@code maquinas-estado.md}, seção 5).
 *
 * <p>Como as {@link RegrasDaDivida}, são funções puras, testadas sem Spring e sem MySQL: o
 * {@link ServicoAdiantamentos} busca as parcelas no banco, entrega a lista aqui e grava o
 * resultado.
 */
final class RegrasDoAdiantamento {

    private RegrasDoAdiantamento() {
    }

    /** O valor pago e o valor abatido depois de conferidos: positivos e com escala 2. */
    record ValoresConferidos(BigDecimal pago, BigDecimal abatido) {
    }

    /** Confere o que não pode faltar, antes de o serviço buscar a dívida. O cartão é opcional. */
    static void exigirCamposObrigatorios(DadosDoAdiantamento dados) {
        if (dados == null) {
            throw new IllegalArgumentException("Informe os dados do adiantamento.");
        }
        exigir(dados.dividaId() != null, "Escolha a dívida.");
        exigir(dados.valorPago() != null, "Informe o valor pago.");
        exigir(dados.valorAbatido() != null, "Informe o valor abatido.");
        exigir(dados.dataPagamento() != null, "Informe a data do pagamento.");
    }

    /**
     * O valor pago não pode passar do valor abatido (RF12): pagar mais do que o credor abate não
     * é um desconto, e a diferença não teria para onde ir.
     */
    static ValoresConferidos conferirValores(BigDecimal pago, BigDecimal abatido) {
        exigir(pago.signum() > 0, "O valor pago deve ser maior que zero.");
        exigir(abatido.signum() > 0, "O valor abatido deve ser maior que zero.");
        BigDecimal pagoEmCentavos = RegrasDoLancamento.valorEmCentavos(pago);
        BigDecimal abatidoEmCentavos = RegrasDoLancamento.valorEmCentavos(abatido);
        // compareTo, e não equals nem >: em BigDecimal, equals também compara a escala (ADR-005).
        exigir(pagoEmCentavos.compareTo(abatidoEmCentavos) <= 0,
                "O valor pago (R$ " + ValorEmReais.formatar(pagoEmCentavos)
                        + ") não pode ser maior que o valor abatido (R$ "
                        + ValorEmReais.formatar(abatidoEmCentavos) + ").");
        return new ValoresConferidos(pagoEmCentavos, abatidoEmCentavos);
    }

    /**
     * Calcula o abatimento: percorre as parcelas da última para a primeira; cada uma que cabe
     * inteira no valor que falta abater é excluída, e o que sobrar reduz a parcela seguinte nesse
     * percurso. Assim o saldo devedor cai exatamente o valor abatido.
     *
     * <p>Exemplo do ERS: cinco parcelas de R$ 300,00 (saldo R$ 1.500,00) e R$ 500,00 abatidos →
     * a quinta é excluída e a quarta cai para R$ 100,00 (saldo R$ 1.000,00).
     *
     * @param abativeis as parcelas a vencer, da primeira para a última (em ordem de número)
     * @param valorAbatido já conferido por {@link #conferirValores}
     * @throws IllegalArgumentException se o valor abatido for maior que o saldo devedor
     */
    static Abatimento abater(List<ParcelaAbativel> abativeis, BigDecimal valorAbatido) {
        BigDecimal saldo = abativeis.stream()
                .map(ParcelaAbativel::valor)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        exigir(valorAbatido.compareTo(saldo) <= 0,
                "O valor abatido (R$ " + ValorEmReais.formatar(valorAbatido)
                        + ") é maior que o saldo devedor (R$ " + ValorEmReais.formatar(saldo) + ").");

        List<Long> excluidas = new ArrayList<>();
        ReducaoDeParcela reducao = null;
        BigDecimal faltaAbater = valorAbatido;
        for (int i = abativeis.size() - 1; i >= 0 && faltaAbater.signum() > 0; i--) {
            ParcelaAbativel parcela = abativeis.get(i);
            if (parcela.valor().compareTo(faltaAbater) <= 0) {
                excluidas.add(parcela.lancamentoId());
                faltaAbater = faltaAbater.subtract(parcela.valor());
            } else {
                reducao = new ReducaoDeParcela(parcela.lancamentoId(), parcela.valor().subtract(faltaAbater));
                faltaAbater = BigDecimal.ZERO;
            }
        }
        return new Abatimento(excluidas, reducao, saldo.subtract(valorAbatido));
    }

    private static void exigir(boolean condicao, String mensagem) {
        if (!condicao) {
            throw new IllegalArgumentException(mensagem);
        }
    }
}
