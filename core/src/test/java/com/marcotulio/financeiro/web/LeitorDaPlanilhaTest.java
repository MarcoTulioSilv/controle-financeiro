package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Leitura da planilha mensal, na estrutura do ERS, Apêndice C (RF11). Planilhas sintéticas. */
class LeitorDaPlanilhaTest {

    private static final LocalDate DIA_3 = LocalDate.of(2026, 10, 3);
    private static final LocalDate DIA_5 = LocalDate.of(2026, 10, 5);

    @Test
    void leDespesasERendaComOTipoVindoDoBloco() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "150.00", "Mercado", "Alimentação")
                .renda(DIA_5, "5000.00", "Salário", "Trabalho A")
                .emBytes();

        // Act
        PlanilhaLida planilha = ler(arquivo);

        // Assert
        assertThat(planilha.nomeDoArquivo()).isEqualTo("outubro.xlsx");
        assertThat(planilha.linhas()).containsExactly(
                new LinhaDaPlanilha(5, TipoLancamento.DESPESA, DIA_3, new BigDecimal("150.00"),
                        "Mercado", "Alimentação", List.of()),
                new LinhaDaPlanilha(5, TipoLancamento.RECEITA, DIA_5, new BigDecimal("5000.00"),
                        "Salário", "Trabalho A", List.of()));
    }

    @Test
    void valorGanhaEscalaDois() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica().despesa(DIA_3, "150.5", "Mercado", "Alimentação").emBytes();

        // Act
        BigDecimal valor = ler(arquivo).linhas().getFirst().valor();

        // Assert
        assertThat(valor).isEqualTo(new BigDecimal("150.50"));
    }

    @Test
    void valorComMaisDeDuasCasasEhArredondadoPeloArredondamentoBancario() {
        // Arrange: resto de conta e resultado de fórmula, como o arquivo exportado guarda
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "106.17999999999999", "Celular", "Compras")
                .despesa(DIA_3, "0.125", "Arredonda para o par de baixo", "Compras")
                .despesa(DIA_3, "0.135", "Arredonda para o par de cima", "Compras")
                .emBytes();

        // Act
        List<BigDecimal> valores = ler(arquivo).linhas().stream().map(LinhaDaPlanilha::valor).toList();

        // Assert
        assertThat(valores).containsExactly(
                new BigDecimal("106.18"), new BigDecimal("0.12"), new BigDecimal("0.14"));
    }

    @Test
    void valorCalculadoPorFormulaUsaOResultadoGuardadoNoArquivo() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica().despesaComFormula(DIA_3, "50+56.18", "Celular", "Compras").emBytes();

        // Act
        BigDecimal valor = ler(arquivo).linhas().getFirst().valor();

        // Assert
        assertThat(valor).isEqualTo(new BigDecimal("106.18"));
    }

    @Test
    void formulaSemResultadoGuardadoViraProblemaDaLinhaSemInterromperALeitura() {
        // Arrange: o valor da linha 5 (Transações!C5) é uma fórmula que o arquivo não calculou
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "10.00", "Celular", "Compras")
                .despesa(DIA_3, "20.00", "Leite", "Alimentação")
                .formulaSemResultadoEmTransacoes(4, 2, "50+56.18")
                .emBytes();

        // Act
        PlanilhaLida planilha = ler(arquivo);

        // Assert
        assertThat(planilha.linhas()).hasSize(2);
        LinhaDaPlanilha comFormula = planilha.linhas().getFirst();
        assertThat(comFormula.valor()).isNull();
        assertThat(comFormula.problemas()).containsExactly("A célula Transações!C5 tem uma fórmula sem o resultado"
                + " guardado no arquivo: abra a planilha no Excel, salve e envie de novo.");
        assertThat(planilha.linhas().get(1).problemas()).isEmpty();
    }

    @Test
    void dataComFormulaSemResultadoNaoViraUmaDataInventada() {
        // Arrange: sem o resultado, o POI leria a data como 31/12/1899
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "10.00", "Pão", "Alimentação")
                .formulaSemResultadoEmTransacoes(4, 1, "DATE(2026,10,3)")
                .emBytes();

        // Act
        LinhaDaPlanilha linha = ler(arquivo).linhas().getFirst();

        // Assert
        assertThat(linha.data()).isNull();
        assertThat(linha.problemas()).singleElement().asString().contains("Transações!B5");
    }

    @Test
    void textoComFormulaSemResultadoNaoViraZero() {
        // Arrange: a descrição (Transações!D5) é uma fórmula sem resultado
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "10.00", "Pão", "Alimentação")
                .formulaSemResultadoEmTransacoes(4, 3, "\"P\"&\"ão\"")
                .emBytes();

        // Act
        LinhaDaPlanilha linha = ler(arquivo).linhas().getFirst();

        // Assert
        assertThat(linha.descricao()).isEmpty();
        assertThat(linha.problemas()).singleElement().asString().contains("Transações!D5");
    }

    @Test
    void saldoInicialComFormulaSemResultadoEhSinalizado() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica().saldoInicialComFormulaSemResultado("1000+500").emBytes();

        // Act
        PlanilhaLida planilha = ler(arquivo);

        // Assert
        assertThat(planilha.saldoInicial()).isNull();
        assertThat(planilha.problemaNoSaldoInicial()).isEqualTo("A célula Resumo!L8 tem uma fórmula sem o"
                + " resultado guardado no arquivo: abra a planilha no Excel, salve e envie de novo.");
    }

    @Test
    void ignoraLinhasComAsQuatroCelulasVaziasELeCadaBlocoAteOFim() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "10.00", "Pão", "Alimentação")
                .linhaVaziaNasDespesas()
                .despesa(DIA_3, "20.00", "Leite", "Alimentação")
                .renda(DIA_5, "300.00", "Bico", "Bicos Ana")
                .emBytes();

        // Act
        List<String> linhas = ler(arquivo).linhas().stream()
                .map(linha -> linha.tipo() + " " + linha.numeroDaLinha() + " " + linha.descricao())
                .toList();

        // Assert
        assertThat(linhas).containsExactly("DESPESA 5 Pão", "DESPESA 7 Leite", "RECEITA 5 Bico");
    }

    @Test
    void ignoraAsLinhasDeTituloEAsColunasDeKEmDiante() {
        // Arrange: anotações na coluna K e na linha 3, fora das tabelas
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, "10.00", "Pão", "Alimentação")
                .textoEmTransacoes(4, 10, "anotação na coluna K")
                .textoEmTransacoes(2, 1, "subtítulo na linha 3")
                .emBytes();

        // Act
        PlanilhaLida planilha = ler(arquivo);

        // Assert
        assertThat(planilha.linhas()).hasSize(1);
        assertThat(planilha.linhas().getFirst().descricao()).isEqualTo("Pão");
    }

    @Test
    void dataQueNaoEhCelulaDeDataEhSinalizada() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica()
                .despesaEmTexto("03/10/2026", null, "Mercado", "Alimentação")
                .despesa(null, "10.00", "Sem data", "Alimentação")
                .emBytes();

        // Act
        List<LinhaDaPlanilha> linhas = ler(arquivo).linhas();

        // Assert
        assertThat(linhas.get(0).data()).isNull();
        assertThat(linhas.get(0).problemas()).contains("A data não é uma célula de data: \"03/10/2026\".");
        assertThat(linhas.get(1).problemas()).containsExactly("Sem data.");
    }

    @Test
    void valorVazioZeroNegativoOuEmTextoEhSinalizado() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica()
                .despesa(DIA_3, null, "Sem valor", "Alimentação")
                .despesa(DIA_3, "0", "Zero", "Alimentação")
                .despesa(DIA_3, "-10.00", "Negativo", "Alimentação")
                .despesaEmTexto(null, "R$ 10,00", "Em texto", "Alimentação")
                .emBytes();

        // Act
        List<LinhaDaPlanilha> linhas = ler(arquivo).linhas();

        // Assert
        assertThat(linhas).allSatisfy(linha -> assertThat(linha.valor()).isNull());
        assertThat(linhas.get(0).problemas()).containsExactly("Sem valor.");
        assertThat(linhas.get(1).problemas()).containsExactly("O valor deve ser maior que zero: 0.");
        assertThat(linhas.get(2).problemas()).containsExactly("O valor deve ser maior que zero: -10.00.");
        assertThat(linhas.get(3).problemas()).containsExactly(
                "Sem data.", "O valor não é uma célula numérica: \"R$ 10,00\".");
    }

    @Test
    void leOSaldoInicialDaCelulaL8DoResumo() {
        // Arrange
        byte[] arquivo = new PlanilhaSintetica().saldoInicial("-1250.5").emBytes();

        // Act
        PlanilhaLida planilha = ler(arquivo);

        // Assert
        assertThat(planilha.saldoInicial()).isEqualTo(new BigDecimal("-1250.50"));
        assertThat(planilha.problemaNoSaldoInicial()).isNull();
    }

    @Test
    void saldoInicialVazioFicaNuloESaldoEmTextoEhSinalizado() {
        // Arrange
        byte[] vazio = new PlanilhaSintetica().emBytes();
        byte[] emTexto = new PlanilhaSintetica().saldoInicialEmTexto("mil reais").emBytes();

        // Act
        PlanilhaLida semSaldo = ler(vazio);
        PlanilhaLida comTexto = ler(emTexto);

        // Assert
        assertThat(semSaldo.saldoInicial()).isNull();
        assertThat(semSaldo.problemaNoSaldoInicial()).isNull();
        assertThat(comTexto.saldoInicial()).isNull();
        assertThat(comTexto.problemaNoSaldoInicial())
                .isEqualTo("O saldo inicial (Resumo!L8) não é uma célula numérica: \"mil reais\".");
    }

    @Test
    void recusaArquivoSemUmaDasAbas() {
        // Arrange
        byte[] semTransacoes = new PlanilhaSintetica().semAAba("Transações");

        // Act e Assert
        assertThatThrownBy(() -> ler(semTransacoes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O arquivo outubro.xlsx não tem a aba Transações.");
    }

    @Test
    void recusaArquivoComOsBlocosForaDoLugar() {
        // Arrange: o título da coluna G não é "Renda"
        byte[] arquivo = new PlanilhaSintetica().textoEmTransacoes(1, 6, "Outra coisa").emBytes();

        // Act e Assert
        assertThatThrownBy(() -> ler(arquivo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O arquivo outubro.xlsx não segue o modelo: a célula Transações!G2 deveria ser \"Renda\".");
    }

    @Test
    void recusaArquivoQueNaoEhUmaPlanilhaXlsx() {
        // Arrange
        byte[] arquivo = "isto não é uma planilha".getBytes(StandardCharsets.UTF_8);

        // Act e Assert
        assertThatThrownBy(() -> ler(arquivo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("O arquivo outubro.xlsx não é uma planilha .xlsx válida.");
    }

    private static PlanilhaLida ler(byte[] arquivo) {
        return LeitorDaPlanilha.ler("outubro.xlsx", new ByteArrayInputStream(arquivo));
    }
}
