package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import com.marcotulio.financeiro.lancamento.DadosDaDivida;
import com.marcotulio.financeiro.lancamento.DadosDoLancamento;
import com.marcotulio.financeiro.lancamento.LancamentoRegistrado;
import com.marcotulio.financeiro.lancamento.TipoDivida;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Os campos do formulário de lançamento, como chegam do navegador.
 *
 * <p>O Spring preenche este objeto pelos {@code name} dos campos da página ("data binding"),
 * usando os {@code set...}; o Thymeleaf lê os {@code get...} para mostrar o que foi digitado.
 * Campo vazio vira {@code null}. Um texto que não pode ser convertido (uma data impossível, por
 * exemplo) vira um erro de conversão, com a mensagem do {@code messages.properties}.
 *
 * <p>O valor fica como texto porque é digitado no formato brasileiro ({@code 1.234,56}), que só o
 * {@link ValorEmReais} entende. As regras do lançamento não ficam aqui: quem confere tudo são os
 * serviços, e a tela só mostra a mensagem deles.
 */
class FormularioLancamento {

    private TipoLancamento tipo;
    private String valor;
    private String descricao;
    private Long categoriaId;
    private Long destinatarioId;

    /** O {@code <input type="date">} envia a data no padrão ISO: {@code 2026-10-10}. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate dataCompra;

    private Long cartaoId;
    private Integer parcelas;

    /** O {@code <input type="month">} envia o mês no padrão ISO: {@code 2026-10}. */
    @DateTimeFormat(pattern = "yyyy-MM")
    private YearMonth mesReferencia;

    /**
     * Um formulário em branco, com a data de hoje e o tipo despesa, o mais comum. O "para quem"
     * fica sem escolha: o sistema nunca supõe a quem o lançamento se destina (RF13).
     */
    static FormularioLancamento novo(LocalDate hoje) {
        FormularioLancamento formulario = new FormularioLancamento();
        formulario.tipo = TipoLancamento.DESPESA;
        formulario.dataCompra = hoje;
        return formulario;
    }

    /** O formulário preenchido com um lançamento gravado, para a edição. */
    static FormularioLancamento paraEditar(LancamentoRegistrado lancamento) {
        FormularioLancamento formulario = new FormularioLancamento();
        formulario.tipo = lancamento.tipo();
        formulario.valor = ValorEmReais.formatar(lancamento.valor());
        formulario.descricao = lancamento.descricao();
        formulario.categoriaId = lancamento.categoriaId();
        formulario.destinatarioId = lancamento.destinatarioId();
        formulario.dataCompra = lancamento.dataCompra();
        formulario.cartaoId = lancamento.cartaoId();
        formulario.mesReferencia = mesInformadoAMao(lancamento);
        return formulario;
    }

    /**
     * O mês de referência só aparece na edição se tiver sido informado à mão. Se viesse sempre
     * preenchido, a edição o trataria como informado, e mudar a data ou o cartão deixaria de
     * recalcular o mês (RF01).
     *
     * <p>Calculado é o mês da compra, sem cartão, ou o da fatura, com cartão. O lançamento no
     * cartão fica sem fatura exatamente quando o mês informado difere do mês da fatura.
     */
    private static YearMonth mesInformadoAMao(LancamentoRegistrado lancamento) {
        boolean calculado = lancamento.cartaoId() == null
                ? lancamento.mesReferencia().equals(YearMonth.from(lancamento.dataCompra()))
                : lancamento.faturaId() != null;
        return calculado ? null : lancamento.mesReferencia();
    }

    boolean ehParcelado() {
        return parcelas != null;
    }

    /**
     * Os dados de um lançamento avulso.
     *
     * @throws IllegalArgumentException se o valor estiver fora do formato
     */
    DadosDoLancamento paraLancamento() {
        return new DadosDoLancamento(tipo, ValorEmReais.ler(valor), descricao, categoriaId, destinatarioId,
                dataCompra, cartaoId, mesReferencia);
    }

    /**
     * Os dados de uma compra parcelada (RF12). No formulário, o valor digitado é o total da
     * compra (ADR-005), e a categoria escolhida é ignorada: toda parcela vai para Dívidas.
     *
     * <p>Com cartão, é um parcelamento de cartão; sem cartão, um financiamento. O formulário não
     * pergunta o tipo da dívida porque, no MVP 1, o tipo não muda nenhum cálculo.
     *
     * @throws IllegalArgumentException se não for uma despesa, se o mês de referência tiver sido
     *     informado ou se o valor estiver fora do formato
     */
    DadosDaDivida paraDivida() {
        if (tipo == null) {
            throw new IllegalArgumentException("Informe se é receita ou despesa.");
        }
        if (tipo != TipoLancamento.DESPESA) {
            throw new IllegalArgumentException("Só despesas podem ser parceladas.");
        }
        if (mesReferencia != null) {
            throw new IllegalArgumentException(
                    "Numa compra parcelada o mês de referência é calculado: deixe-o em branco.");
        }
        TipoDivida tipoDivida = cartaoId == null ? TipoDivida.FINANCIAMENTO : TipoDivida.PARCELAMENTO_CARTAO;
        return new DadosDaDivida(tipoDivida, descricao, null, ValorEmReais.ler(valor), parcelas, destinatarioId,
                dataCompra, cartaoId);
    }

    // ----- usados pelo Spring e pelo Thymeleaf -----

    public TipoLancamento getTipo() {
        return tipo;
    }

    public void setTipo(TipoLancamento tipo) {
        this.tipo = tipo;
    }

    public String getValor() {
        return valor;
    }

    public void setValor(String valor) {
        this.valor = valor;
    }

    public String getDescricao() {
        return descricao;
    }

    public void setDescricao(String descricao) {
        this.descricao = descricao;
    }

    public Long getCategoriaId() {
        return categoriaId;
    }

    public void setCategoriaId(Long categoriaId) {
        this.categoriaId = categoriaId;
    }

    public Long getDestinatarioId() {
        return destinatarioId;
    }

    public void setDestinatarioId(Long destinatarioId) {
        this.destinatarioId = destinatarioId;
    }

    public LocalDate getDataCompra() {
        return dataCompra;
    }

    public void setDataCompra(LocalDate dataCompra) {
        this.dataCompra = dataCompra;
    }

    public Long getCartaoId() {
        return cartaoId;
    }

    public void setCartaoId(Long cartaoId) {
        this.cartaoId = cartaoId;
    }

    public Integer getParcelas() {
        return parcelas;
    }

    public void setParcelas(Integer parcelas) {
        this.parcelas = parcelas;
    }

    public YearMonth getMesReferencia() {
        return mesReferencia;
    }

    public void setMesReferencia(YearMonth mesReferencia) {
        this.mesReferencia = mesReferencia;
    }
}
