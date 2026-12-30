package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Lê um arquivo mensal da planilha (.xlsx) na estrutura do ERS, Apêndice C (RF11).
 *
 * <p>O arquivo é lido do {@link InputStream}, em memória, e nunca gravado no disco. O leitor só
 * traduz as células: quem decide o que fazer com cada linha é a prévia da importação.
 */
final class LeitorDaPlanilha {

    // Linhas e colunas contadas a partir de zero, como no Apache POI: a linha 5 é a 4; a coluna B é a 1.
    private static final int LINHA_DOS_TITULOS = 1;
    private static final int PRIMEIRA_LINHA_DE_DADOS = 4;
    private static final int COLUNA_DAS_DESPESAS = 1; // B a E
    private static final int COLUNA_DA_RENDA = 6; // G a J
    private static final int LINHA_DO_SALDO_INICIAL = 7; // L8
    private static final int COLUNA_DO_SALDO_INICIAL = 11;

    private LeitorDaPlanilha() {
    }

    /**
     * @param nomeDoArquivo só para as mensagens e a prévia
     * @throws IllegalArgumentException se o arquivo não for um .xlsx ou não seguir o modelo
     */
    static PlanilhaLida ler(String nomeDoArquivo, InputStream conteudo) {
        try (XSSFWorkbook pasta = abrir(nomeDoArquivo, conteudo)) {
            Sheet transacoes = aba(pasta, "Transações", nomeDoArquivo);
            Sheet resumo = aba(pasta, "Resumo", nomeDoArquivo);
            // O formatador escreve uma célula como ela aparece na planilha. Ele não é seguro para
            // várias threads ao mesmo tempo, por isso um por leitura.
            DataFormatter formatador = new DataFormatter(Locale.of("pt", "BR"));
            formatador.setUseCachedValuesForFormulaCells(true);
            exigirTitulo(transacoes, COLUNA_DAS_DESPESAS, "Despesas", "B2", nomeDoArquivo, formatador);
            exigirTitulo(transacoes, COLUNA_DA_RENDA, "Renda", "G2", nomeDoArquivo, formatador);

            List<LinhaDaPlanilha> linhas = new ArrayList<>();
            linhas.addAll(lerBloco(transacoes, COLUNA_DAS_DESPESAS, TipoLancamento.DESPESA, formatador));
            linhas.addAll(lerBloco(transacoes, COLUNA_DA_RENDA, TipoLancamento.RECEITA, formatador));
            Cell saldoInicial = celula(resumo.getRow(LINHA_DO_SALDO_INICIAL), COLUNA_DO_SALDO_INICIAL);
            return comSaldoInicial(nomeDoArquivo, saldoInicial, linhas, formatador);
        } catch (IOException erro) {
            // Só o close() chega aqui; numa pasta em memória, não há o que fechar no disco.
            throw new UncheckedIOException(erro);
        }
    }

    /**
     * O POI recusa um arquivo que não é .xlsx com exceções de vários tipos (arquivo vazio, não é
     * um .zip, .xls antigo...). Para o usuário, todas querem dizer a mesma coisa.
     *
     * <p>O POI também protege contra "bombas de zip" (um arquivo pequeno que, descompactado,
     * ocuparia gigabytes): ele recusa entradas com taxa de compressão suspeita.
     */
    private static XSSFWorkbook abrir(String nomeDoArquivo, InputStream conteudo) {
        try {
            return new XSSFWorkbook(conteudo);
        } catch (IOException | RuntimeException erro) {
            throw new IllegalArgumentException(
                    "O arquivo " + nomeDoArquivo + " não é uma planilha .xlsx válida.", erro);
        }
    }

    private static Sheet aba(XSSFWorkbook pasta, String nome, String nomeDoArquivo) {
        Sheet aba = pasta.getSheet(nome);
        if (aba == null) {
            throw new IllegalArgumentException("O arquivo " + nomeDoArquivo + " não tem a aba " + nome + ".");
        }
        return aba;
    }

    /** O título de cada bloco garante que despesas não serão lidas como receitas, ou o contrário. */
    private static void exigirTitulo(
            Sheet transacoes, int coluna, String esperado, String endereco, String nomeDoArquivo,
            DataFormatter formatador) {
        String titulo = texto(celula(transacoes.getRow(LINHA_DOS_TITULOS), coluna), formatador);
        if (!ComparacaoDeNomes.iguais(titulo, esperado)) {
            throw new IllegalArgumentException("O arquivo " + nomeDoArquivo + " não segue o modelo: a célula Transações!"
                    + endereco + " deveria ser \"" + esperado + "\".");
        }
    }

    /** Cada bloco é lido de forma independente, até a última linha da aba (ERS, Apêndice C.2). */
    private static List<LinhaDaPlanilha> lerBloco(
            Sheet transacoes, int primeiraColuna, TipoLancamento tipo, DataFormatter formatador) {
        List<LinhaDaPlanilha> linhas = new ArrayList<>();
        for (int indice = PRIMEIRA_LINHA_DE_DADOS; indice <= transacoes.getLastRowNum(); indice++) {
            Row linha = transacoes.getRow(indice);
            List<String> problemas = new ArrayList<>();
            Cell data = celula(linha, primeiraColuna);
            Cell valor = celula(linha, primeiraColuna + 1);
            String descricao = textoDaLinha(celula(linha, primeiraColuna + 2), problemas, formatador);
            String categoria = textoDaLinha(celula(linha, primeiraColuna + 3), problemas, formatador);
            if (vazia(data) && vazia(valor) && descricao.isEmpty() && categoria.isEmpty() && problemas.isEmpty()) {
                continue;
            }
            linhas.add(new LinhaDaPlanilha(
                    indice + 1, // o número que o usuário vê na planilha
                    tipo,
                    data(data, problemas, formatador),
                    valor(valor, problemas, formatador),
                    descricao,
                    categoria,
                    problemas));
        }
        return linhas;
    }

    private static LocalDate data(Cell celula, List<String> problemas, DataFormatter formatador) {
        if (semResultadoGuardado(celula)) {
            problemas.add(formulaSemResultado(celula));
            return null;
        }
        if (vazia(celula)) {
            problemas.add("Sem data.");
            return null;
        }
        if (tipoDoConteudo(celula) != CellType.NUMERIC || !DateUtil.isCellDateFormatted(celula)) {
            problemas.add("A data não é uma célula de data: \"" + texto(celula, formatador) + "\".");
            return null;
        }
        return celula.getLocalDateTimeCellValue().toLocalDate();
    }

    private static BigDecimal valor(Cell celula, List<String> problemas, DataFormatter formatador) {
        if (semResultadoGuardado(celula)) {
            problemas.add(formulaSemResultado(celula));
            return null;
        }
        if (vazia(celula)) {
            problemas.add("Sem valor.");
            return null;
        }
        BigDecimal valor = numero(celula);
        if (valor == null) {
            problemas.add("O valor não é uma célula numérica: \"" + texto(celula, formatador) + "\".");
            return null;
        }
        if (valor.signum() <= 0) {
            problemas.add("O valor deve ser maior que zero: " + valor.toPlainString() + ".");
            return null;
        }
        return comEscalaDois(valor);
    }

    private static PlanilhaLida comSaldoInicial(
            String nomeDoArquivo, Cell celula, List<LinhaDaPlanilha> linhas, DataFormatter formatador) {
        if (semResultadoGuardado(celula)) {
            return new PlanilhaLida(nomeDoArquivo, null, formulaSemResultado(celula), linhas);
        }
        if (vazia(celula)) {
            return new PlanilhaLida(nomeDoArquivo, null, null, linhas);
        }
        BigDecimal saldo = numero(celula);
        if (saldo == null) {
            return new PlanilhaLida(nomeDoArquivo, null,
                    "O saldo inicial (Resumo!L8) não é uma célula numérica: \"" + texto(celula, formatador) + "\".",
                    linhas);
        }
        return new PlanilhaLida(nomeDoArquivo, comEscalaDois(saldo), null, linhas);
    }

    /**
     * O número exatamente como está escrito no arquivo ({@code <v>106.18</v>}), sem passar por
     * {@code double} (ADR-005): o {@code getNumericCellValue()} do POI devolveria um {@code double}.
     * Numa fórmula, é o último resultado calculado, que o arquivo também guarda.
     *
     * @return {@code null} se a célula não for numérica
     */
    private static BigDecimal numero(Cell celula) {
        if (tipoDoConteudo(celula) != CellType.NUMERIC) {
            return null;
        }
        return new BigDecimal(((XSSFCell) celula).getRawValue());
    }

    /**
     * O arquivo pode guardar mais casas do que os centavos: o resultado de uma fórmula
     * ({@code =320/3}) ou um resto de conta em ponto flutuante ({@code 106.17999999999999}). A
     * planilha mostra esses valores arredondados, e o arredondamento é o bancário (ADR-005).
     */
    private static BigDecimal comEscalaDois(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_EVEN);
    }

    /**
     * O Excel guarda, junto com cada fórmula, o último resultado calculado. Um arquivo gerado por
     * outro programa pode trazer só a fórmula. Sem o resultado, o POI leria zero (ou a data
     * 31/12/1899) no lugar do valor: a célula vira um problema da linha, e não um valor inventado.
     */
    private static boolean semResultadoGuardado(Cell celula) {
        return celula != null && celula.getCellType() == CellType.FORMULA && ((XSSFCell) celula).getRawValue() == null;
    }

    /** A mensagem diz a aba e a célula ("Transações!C5"); o arquivo e a linha aparecem na prévia. */
    private static String formulaSemResultado(Cell celula) {
        return "A célula " + celula.getSheet().getSheetName() + "!" + celula.getAddress().formatAsString()
                + " tem uma fórmula sem o resultado guardado no arquivo: abra a planilha no Excel, salve e envie de novo.";
    }

    /** O texto da descrição ou da categoria; uma fórmula sem resultado vira problema da linha. */
    private static String textoDaLinha(Cell celula, List<String> problemas, DataFormatter formatador) {
        if (semResultadoGuardado(celula)) {
            problemas.add(formulaSemResultado(celula));
            return "";
        }
        return texto(celula, formatador);
    }

    /** Numa fórmula, o tipo do resultado guardado; nas demais células, o tipo da própria célula. */
    private static CellType tipoDoConteudo(Cell celula) {
        return celula.getCellType() == CellType.FORMULA ? celula.getCachedFormulaResultType() : celula.getCellType();
    }

    private static boolean vazia(Cell celula) {
        return celula == null
                || tipoDoConteudo(celula) == CellType.BLANK
                || (tipoDoConteudo(celula) == CellType.STRING && celula.getStringCellValue().isBlank());
    }

    private static String texto(Cell celula, DataFormatter formatador) {
        return celula == null ? "" : formatador.formatCellValue(celula).strip();
    }

    private static Cell celula(Row linha, int coluna) {
        return linha == null ? null : linha.getCell(coluna);
    }
}
