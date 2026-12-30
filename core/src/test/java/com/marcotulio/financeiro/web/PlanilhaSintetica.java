package com.marcotulio.financeiro.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Uma planilha mensal falsa, montada no próprio teste com o Apache POI, na estrutura do ERS,
 * Apêndice C: abas {@code Resumo} e {@code Transações}, Despesas em B–E e Renda em G–J, cabeçalho
 * na linha 4 e lançamentos a partir da linha 5. Só dados fictícios: os testes nunca leem a
 * planilha real.
 *
 * <p>Os valores numéricos são gravados como texto direto no XML da célula ({@code <v>150.00</v>}),
 * que é como o arquivo exportado os guarda. Assim o teste não passa por {@code double}, que o
 * {@code setCellValue} do POI exigiria.
 */
final class PlanilhaSintetica {

    // Colunas, contadas a partir de zero: A = 0, B = 1...
    private static final int COLUNA_B = 1;
    private static final int COLUNA_G = 6;
    private static final int COLUNA_J = 9;
    private static final int COLUNA_L = 11;
    private static final int PRIMEIRA_LINHA_DE_DADOS = 4; // a linha 5 da planilha

    private final XSSFWorkbook pasta = new XSSFWorkbook();
    private final XSSFSheet resumo = pasta.createSheet("Resumo");
    private final XSSFSheet transacoes = pasta.createSheet("Transações");
    private final CellStyle estiloDeData = pasta.createCellStyle();
    private int proximaDespesa = PRIMEIRA_LINHA_DE_DADOS;
    private int proximaRenda = PRIMEIRA_LINHA_DE_DADOS;
    private final List<XSSFCell> formulasSemResultado = new ArrayList<>();

    PlanilhaSintetica() {
        estiloDeData.setDataFormat(pasta.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
        texto(transacoes, 0, COLUNA_B, "Instruções: registre aqui as transações do mês.");
        texto(transacoes, 1, COLUNA_B, "Despesas");
        texto(transacoes, 1, COLUNA_G, "Renda");
        for (int inicio : new int[] {COLUNA_B, COLUNA_G}) {
            texto(transacoes, 3, inicio, "Data");
            texto(transacoes, 3, inicio + 1, "Valor");
            texto(transacoes, 3, inicio + 2, "Descrição");
            texto(transacoes, 3, inicio + 3, "Categoria");
        }
        texto(resumo, 7, COLUNA_J, "Saldo inicial");
    }

    /** Uma despesa com data e valor numérico ({@code valor} como no XML: {@code "150.00"}). */
    PlanilhaSintetica despesa(LocalDate data, String valor, String descricao, String categoria) {
        linha(proximaDespesa++, COLUNA_B, data, valor, descricao, categoria);
        return this;
    }

    /** Uma receita, no bloco "Renda". */
    PlanilhaSintetica renda(LocalDate data, String valor, String descricao, String categoria) {
        linha(proximaRenda++, COLUNA_G, data, valor, descricao, categoria);
        return this;
    }

    /** Uma despesa em que a data e o valor foram digitados como texto, e não como data e número. */
    PlanilhaSintetica despesaEmTexto(String data, String valor, String descricao, String categoria) {
        int linha = proximaDespesa++;
        texto(transacoes, linha, COLUNA_B, data);
        texto(transacoes, linha, COLUNA_B + 1, valor);
        texto(transacoes, linha, COLUNA_B + 2, descricao);
        texto(transacoes, linha, COLUNA_B + 3, categoria);
        return this;
    }

    /**
     * Uma despesa cujo valor é uma fórmula (ex.: {@code "50+56.18"}). O arquivo guarda a fórmula e
     * o último resultado calculado, que o {@link #emBytes()} preenche antes de gravar.
     */
    PlanilhaSintetica despesaComFormula(LocalDate data, String formula, String descricao, String categoria) {
        int linha = proximaDespesa++;
        linha(linha, COLUNA_B, data, null, descricao, categoria);
        celula(transacoes, linha, COLUNA_B + 1, CellType.FORMULA).setCellFormula(formula);
        return this;
    }

    /**
     * Troca uma célula da aba Transações (linha e coluna a partir de zero) por uma fórmula sem o
     * resultado guardado, como num arquivo gerado por um programa que não calcula as fórmulas.
     */
    PlanilhaSintetica formulaSemResultadoEmTransacoes(int linha, int coluna, String formula) {
        XSSFCell celula = celula(transacoes, linha, coluna, CellType.FORMULA);
        celula.setCellFormula(formula);
        formulasSemResultado.add(celula);
        return this;
    }

    /** O saldo inicial como uma fórmula sem o resultado guardado. */
    PlanilhaSintetica saldoInicialComFormulaSemResultado(String formula) {
        XSSFCell celula = celula(resumo, 7, COLUNA_L, CellType.FORMULA);
        celula.setCellFormula(formula);
        formulasSemResultado.add(celula);
        return this;
    }

    /** Pula uma linha do bloco de despesas, deixando as quatro células vazias. */
    PlanilhaSintetica linhaVaziaNasDespesas() {
        proximaDespesa++;
        return this;
    }

    /** Escreve um texto numa célula qualquer da aba Transações (linha e coluna a partir de zero). */
    PlanilhaSintetica textoEmTransacoes(int linha, int coluna, String texto) {
        texto(transacoes, linha, coluna, texto);
        return this;
    }

    /** O saldo inicial do mês, em {@code Resumo!L8}, como número. */
    PlanilhaSintetica saldoInicial(String valor) {
        numero(resumo, 7, COLUNA_L, valor);
        return this;
    }

    /** O saldo inicial digitado como texto. */
    PlanilhaSintetica saldoInicialEmTexto(String texto) {
        texto(resumo, 7, COLUNA_L, texto);
        return this;
    }

    /** O arquivo .xlsx, só em memória. */
    byte[] emBytes() {
        try (pasta; ByteArrayOutputStream saida = new ByteArrayOutputStream()) {
            pasta.getCreationHelper().createFormulaEvaluator().evaluateAll();
            for (XSSFCell celula : formulasSemResultado) {
                if (celula.getCTCell().isSetV()) {
                    celula.getCTCell().unsetV(); // apaga o resultado: fica só a fórmula
                }
            }
            pasta.write(saida);
            return saida.toByteArray();
        } catch (IOException erro) {
            throw new UncheckedIOException(erro);
        }
    }

    /** O arquivo sem uma das abas, para testar a recusa. */
    byte[] semAAba(String nome) {
        pasta.removeSheetAt(pasta.getSheetIndex(nome));
        return emBytes();
    }

    private void linha(int linha, int colunaInicial, LocalDate data, String valor, String descricao, String categoria) {
        if (data != null) {
            XSSFCell celula = celula(transacoes, linha, colunaInicial, CellType.NUMERIC);
            celula.setCellValue(data);
            celula.setCellStyle(estiloDeData);
        }
        if (valor != null) {
            numero(transacoes, linha, colunaInicial + 1, valor);
        }
        texto(transacoes, linha, colunaInicial + 2, descricao);
        texto(transacoes, linha, colunaInicial + 3, categoria);
    }

    private static void numero(XSSFSheet aba, int linha, int coluna, String valor) {
        celula(aba, linha, coluna, CellType.NUMERIC).getCTCell().setV(valor);
    }

    private static void texto(XSSFSheet aba, int linha, int coluna, String texto) {
        if (texto != null) {
            celula(aba, linha, coluna, CellType.STRING).setCellValue(texto);
        }
    }

    private static XSSFCell celula(XSSFSheet aba, int linha, int coluna, CellType tipo) {
        Row existente = aba.getRow(linha);
        Row linhaDaAba = existente == null ? aba.createRow(linha) : existente;
        return (XSSFCell) linhaDaAba.createCell(coluna, tipo);
    }
}
