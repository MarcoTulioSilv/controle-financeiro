package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.lancamento.OrigemLancamento;
import com.marcotulio.financeiro.lancamento.ServicoLancamentos;
import com.marcotulio.financeiro.planejamento.ServicoPlanejamento;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava a importação da planilha (RF11) pelos serviços públicos de lançamentos e de planejamento
 * (M5): cada linha passa pelas mesmas regras de um lançamento digitado na tela.
 *
 * <p>Tudo numa transação só: se uma linha for recusada, nada é gravado, nem o saldo inicial. Assim
 * a importação nunca fica pela metade, e o usuário pode corrigir a planilha e enviar de novo.
 *
 * <p>A prévia já recusa um mês importado antes, mas outra importação pode ter sido gravada depois
 * de ela ser montada (em outra aba, por exemplo). Por isso a conferência é repetida aqui, dentro
 * da transação, logo antes de gravar.
 */
@Service
class GravacaoDaImportacao {

    private final ServicoLancamentos lancamentos;
    private final ServicoPlanejamento planejamento;

    GravacaoDaImportacao(ServicoLancamentos lancamentos, ServicoPlanejamento planejamento) {
        this.lancamentos = lancamentos;
        this.planejamento = planejamento;
    }

    /**
     * @return quantos lançamentos foram gravados
     * @throws IllegalArgumentException se a prévia tiver pendências ou se uma linha for recusada;
     *     a mensagem diz em que arquivo e linha estava o problema
     */
    @Transactional
    public int gravar(PreviaDaImportacao previa) {
        if (!previa.podeImportar()) {
            throw new IllegalArgumentException("Resolva as pendências da prévia antes de importar.");
        }
        Set<YearMonth> jaImportados = lancamentos.mesesComLancamentosImportados();
        for (PreviaDaImportacao.Arquivo arquivo : previa.arquivos()) {
            if (jaImportados.contains(arquivo.mes())) {
                throw new IllegalArgumentException("O mês " + arquivo.mes().format(DateTimeFormatter.ofPattern("MM/yyyy"))
                        + " (" + arquivo.nome() + ") já foi importado: importá-lo de novo duplicaria os lançamentos.");
            }
        }
        PreviaDaImportacao.AjusteInicial ajuste = previa.ajusteInicial();
        if (ajuste != null
                && !planejamento.existeAjusteDeReservaComMotivoIniciadoPor(PreviaDaImportacao.MOTIVO_DO_SALDO_INICIAL)) {
            planejamento.registrarAjusteDeReserva(ajuste.data(), ajuste.valor(), ajuste.motivo());
        }
        for (PreviaDaImportacao.LancamentoAImportar lancamento : previa.lancamentos()) {
            try {
                lancamentos.registrar(lancamento.dados(), OrigemLancamento.IMPORTACAO);
            } catch (IllegalArgumentException recusa) {
                // Relançar a exceção desfaz a transação inteira (rollback).
                throw new IllegalArgumentException(lancamento.origem() + ": " + recusa.getMessage(), recusa);
            }
        }
        return previa.lancamentos().size();
    }
}
