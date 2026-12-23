package com.marcotulio.financeiro.lancamento;

import com.marcotulio.financeiro.cadastro.CategoriaCadastrada;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.cartao.FaturaRegistrada;
import com.marcotulio.financeiro.cartao.ServicoFaturas;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Porta de entrada pública dos adiantamentos de dívida, inclusive a quitação antecipada (RF12,
 * {@code maquinas-estado.md}, seção 5).
 *
 * <p>Na web o adiantamento já nasce aplicado: numa única transação, grava o lançamento do
 * pagamento, abate as parcelas e, se o saldo zerar, quita a dívida. Ou tudo é gravado, ou nada.
 * O fluxo do bot (adiantamento pendente, confirmado depois na web) fica para o MVP 2.
 */
@Service
public class ServicoAdiantamentos {

    private final RepositorioDeAdiantamentos adiantamentos;
    private final RepositorioDeDividas dividas;
    private final RepositorioDeLancamentos lancamentos;
    private final ServicoCategorias categorias;
    private final ServicoFaturas faturas;
    private final Clock relogio;

    ServicoAdiantamentos(
            RepositorioDeAdiantamentos adiantamentos,
            RepositorioDeDividas dividas,
            RepositorioDeLancamentos lancamentos,
            ServicoCategorias categorias,
            ServicoFaturas faturas,
            Clock relogio) {
        this.adiantamentos = adiantamentos;
        this.dividas = dividas;
        this.lancamentos = lancamentos;
        this.categorias = categorias;
        this.faturas = faturas;
        this.relogio = relogio;
    }

    /**
     * Registra e aplica um adiantamento.
     *
     * <p>O pagamento é um lançamento de despesa na categoria Dívidas, com o "para quem" da
     * dívida; o mês de referência segue o RF01 (com cartão, o da fatura, RF14). O saldo devedor
     * é o das parcelas posteriores a esse mês: a parcela do próprio mês é paga normalmente.
     *
     * @throws IllegalArgumentException com a mensagem para o usuário, se algum dado for inválido,
     *     a dívida não existir ou já estiver quitada, o valor abatido passar do saldo devedor, o
     *     valor pago passar do abatido ou uma parcela afetada estiver numa fatura travada (RN06)
     * @throws IllegalStateException se a categoria Dívidas não estiver cadastrada
     */
    @Transactional
    public AdiantamentoRegistrado registrar(DadosDoAdiantamento dados) {
        RegrasDoAdiantamento.exigirCamposObrigatorios(dados);
        RegrasDoAdiantamento.ValoresConferidos valores =
                RegrasDoAdiantamento.conferirValores(dados.valorPago(), dados.valorAbatido());

        // A dívida é travada antes de qualquer outra leitura: um segundo adiantamento da mesma
        // dívida espera este terminar e só então calcula o saldo.
        Divida divida = dividas.buscarParaAlterar(dados.dividaId())
                .orElseThrow(() -> new IllegalArgumentException("Dívida não encontrada: " + dados.dividaId() + "."));
        if (divida.estaQuitada()) {
            throw new IllegalArgumentException("A dívida " + divida.descricao() + " já está quitada.");
        }

        LancamentoConferido pagamento = conferirPagamento(dados, valores, divida);
        List<Lancamento> abativeis =
                lancamentos.travarParcelasPosterioresA(divida.id(), pagamento.mesReferencia().atDay(1));
        Abatimento abatimento = RegrasDoAdiantamento.abater(
                abativeis.stream().map(Lancamento::paraAbatimento).toList(), valores.abatido());
        aplicar(abatimento, abativeis);

        Lancamento pagamentoGravado = lancamentos.save(new Lancamento(pagamento, OrigemLancamento.WEB));
        if (abatimento.zeraOSaldo()) {
            divida.quitar(dados.dataPagamento());
        }
        AdiantamentoDivida adiantamento = adiantamentos.save(
                new AdiantamentoDivida(divida.id(), pagamentoGravado.id(), valores.abatido()));
        return adiantamento.paraConsulta(pagamentoGravado.paraConsulta(), abatimento.zeraOSaldo());
    }

    /** O pagamento conferido como qualquer lançamento: as {@link RegrasDoLancamento} decidem o mês. */
    private LancamentoConferido conferirPagamento(
            DadosDoAdiantamento dados, RegrasDoAdiantamento.ValoresConferidos valores, Divida divida) {
        CategoriaCadastrada categoria = categorias
                .buscarPorNomeETipo(ServicoDividas.CATEGORIA_DAS_PARCELAS, TipoCategoria.DESPESA)
                .orElseThrow(() -> new IllegalStateException(
                        "A categoria de despesa " + ServicoDividas.CATEGORIA_DAS_PARCELAS
                                + " não está cadastrada: confira o arquivo de dados iniciais."));
        FaturaRegistrada fatura = dados.cartaoId() == null
                ? null
                : faturas.faturaDaCompra(dados.cartaoId(), dados.dataPagamento());
        DadosDoLancamento lancamento = new DadosDoLancamento(
                TipoLancamento.DESPESA,
                valores.pago(),
                "Adiantamento " + divida.descricao(),
                categoria.id(),
                divida.destinatarioId(),
                dados.dataPagamento(),
                dados.cartaoId(),
                null);
        return RegrasDoLancamento.conferir(lancamento, categoria, fatura);
    }

    /**
     * Exclui e reduz as parcelas, depois de conferir que nenhuma delas está numa fatura
     * conferida ou paga (RN06). A conferência vem antes de qualquer alteração.
     */
    private void aplicar(Abatimento abatimento, List<Lancamento> abativeis) {
        Map<Long, Lancamento> porId = abativeis.stream()
                .collect(Collectors.toMap(Lancamento::id, Function.identity()));
        List<Lancamento> excluidas = abatimento.parcelasExcluidas().stream().map(porId::get).toList();
        Lancamento reduzida = abatimento.reducao() == null ? null : porId.get(abatimento.reducao().lancamentoId());

        excluidas.forEach(this::exigirFaturaDestravada);
        if (reduzida != null) {
            exigirFaturaDestravada(reduzida);
        }

        Instant agora = Instant.now(relogio);
        excluidas.forEach(parcela -> parcela.excluirPorAbatimento(agora));
        if (reduzida != null) {
            reduzida.reduzirValorPara(abatimento.reducao().novoValor());
        }
    }

    private void exigirFaturaDestravada(Lancamento parcela) {
        if (parcela.faturaId() == null) {
            return;
        }
        boolean travada = faturas.buscarPorId(parcela.faturaId())
                .map(fatura -> fatura.status().travaAsCompras())
                .orElse(false);
        if (travada) {
            throw new IllegalArgumentException("A parcela " + parcela.descricao()
                    + " está numa fatura conferida ou paga e não pode ser alterada (RN06).");
        }
    }
}
