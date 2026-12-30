package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import com.marcotulio.financeiro.lancamento.DadosDoAdiantamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Os campos do formulário de adiantamento de dívida, como chegam do navegador (ver o
 * {@link FormularioLancamento}, que segue o mesmo padrão).
 *
 * <p>Os dois valores ficam como texto porque são digitados no formato brasileiro
 * ({@code 1.234,56}). As regras do adiantamento não ficam aqui: quem confere tudo é o
 * {@code ServicoAdiantamentos}, e a tela só mostra a mensagem dele.
 */
class FormularioAdiantamento {

    private static final String FORMATO_ESPERADO = "use o formato 1.234,56 (vírgula antes dos centavos).";

    private Long dividaId;
    private String valorPago;
    private String valorAbatido;

    /** O {@code <input type="date">} envia a data no padrão ISO: {@code 2026-10-10}. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dataPagamento;

    private Long cartaoId;

    /** Um formulário em branco, com a data de hoje. Nenhuma dívida vem escolhida. */
    static FormularioAdiantamento novo(LocalDate hoje) {
        FormularioAdiantamento formulario = new FormularioAdiantamento();
        formulario.dataPagamento = hoje;
        return formulario;
    }

    /**
     * Os dados do adiantamento. Um valor vazio segue como {@code null}, e o serviço pede que seja
     * informado.
     *
     * @throws IllegalArgumentException se um valor estiver fora do formato
     */
    DadosDoAdiantamento paraAdiantamento() {
        return new DadosDoAdiantamento(dividaId, ler(valorPago, "Valor pago"), ler(valorAbatido, "Valor abatido"),
                dataPagamento, cartaoId);
    }

    /** Lê o valor dizendo qual dos dois campos está errado: são dois valores no mesmo formulário. */
    private static BigDecimal ler(String texto, String campo) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            return ValorEmReais.ler(texto);
        } catch (IllegalArgumentException foraDoFormato) {
            throw new IllegalArgumentException(campo + " inválido: " + FORMATO_ESPERADO, foraDoFormato);
        }
    }

    // ----- usados pelo Spring e pelo Thymeleaf -----

    public Long getDividaId() {
        return dividaId;
    }

    public void setDividaId(Long dividaId) {
        this.dividaId = dividaId;
    }

    public String getValorPago() {
        return valorPago;
    }

    public void setValorPago(String valorPago) {
        this.valorPago = valorPago;
    }

    public String getValorAbatido() {
        return valorAbatido;
    }

    public void setValorAbatido(String valorAbatido) {
        this.valorAbatido = valorAbatido;
    }

    public LocalDate getDataPagamento() {
        return dataPagamento;
    }

    public void setDataPagamento(LocalDate dataPagamento) {
        this.dataPagamento = dataPagamento;
    }

    public Long getCartaoId() {
        return cartaoId;
    }

    public void setCartaoId(Long cartaoId) {
        this.cartaoId = cartaoId;
    }
}
