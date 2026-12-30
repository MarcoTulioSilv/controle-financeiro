package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.cadastro.CategoriaCadastrada;
import com.marcotulio.financeiro.cadastro.DestinatarioCadastrado;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import com.marcotulio.financeiro.lancamento.DadosDoLancamento;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A prévia da importação da planilha (RF11): o que será gravado, o que falta escolher e o que
 * merece atenção, antes de qualquer gravação.
 *
 * <p>É uma função pura: recebe as planilhas lidas, as escolhas do usuário e os cadastros, e
 * devolve a prévia. Por isso é testada sem Spring e sem banco. A prévia é montada de novo a cada
 * mudança nas escolhas.
 *
 * <p>Regras (ERS, RF11 e Apêndice C):
 * <ul>
 *   <li>A pessoa no sufixo da categoria ("Moto MT") vira o "para quem" da linha (RF13); a
 *       categoria fica sem o sufixo ("Moto").</li>
 *   <li>Cada categoria da planilha é mapeada para uma categoria do sistema do mesmo tipo, ativa
 *       ou inativa. Nomes iguais, sem contar acentos e maiúsculas, já vêm escolhidos.</li>
 *   <li>O "para quem" da linha prevalece sobre o escolhido em lote para a categoria.</li>
 *   <li>O mês de referência de cada lançamento é o mês do arquivo, como se informado à mão
 *       (RF01). Data anterior ao mês é sinalizada; posterior impede a gravação (RN02).</li>
 *   <li>Só o saldo inicial do mês mais antigo vira ajuste da reserva (RF18), e só se nenhuma
 *       importação anterior já gravou um.</li>
 *   <li>Um mês que já tem lançamentos importados não é importado de novo.</li>
 * </ul>
 *
 * @param pendencias o que impede a importação; vazia, a importação pode ser gravada
 * @param ajusteInicial o saldo inicial que vira ajuste da reserva, ou {@code null} se não houver
 * @param saldoInicialJaImportado uma importação anterior já gravou o saldo inicial
 * @param lancamentos as linhas prontas para gravar (todas, quando não há pendências)
 */
record PreviaDaImportacao(
        List<Arquivo> arquivos,
        List<Grupo> grupos,
        List<String> pendencias,
        AjusteInicial ajusteInicial,
        boolean saldoInicialJaImportado,
        List<LancamentoAImportar> lancamentos) {

    /**
     * O início do motivo do ajuste da reserva gravado pela importação. A tabela do ajuste não tem
     * origem: é por este texto que se sabe que o saldo inicial já foi importado.
     */
    static final String MOTIVO_DO_SALDO_INICIAL = "Saldo inicial da planilha";

    private static final DateTimeFormatter MES_E_ANO = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** "11 de 16 celular": a parcela 11 de uma compra em 16 vezes (RF11). */
    private static final Pattern PARCELA_EM_TEXTO = Pattern.compile("\\b\\d+\\s+de\\s+\\d+\\b", Pattern.CASE_INSENSITIVE);

    /** Um arquivo mensal na prévia, com o mês escolhido ({@code null} se não informado). */
    record Arquivo(int indice, String nome, YearMonth mes, List<Linha> linhas) {
    }

    /**
     * Uma linha da planilha na prévia, com os textos prontos para a página.
     *
     * @param paraQuemEscolhido o "para quem" escolhido para a própria linha, sem contar o lote
     * @param avisos o que merece atenção, mas não impede a gravação
     * @param impedimentos o que impede a gravação
     */
    record Linha(
            int indice,
            int numeroDaLinha,
            TipoLancamento tipo,
            String data,
            String valor,
            String descricao,
            String categoriaNaPlanilha,
            Long paraQuemEscolhido,
            List<String> avisos,
            List<String> impedimentos) {
    }

    /**
     * Uma categoria da planilha, sem a pessoa do sufixo, com as escolhas da prévia.
     *
     * @param categoriaEscolhida o id da categoria do sistema, ou {@code null} se falta escolher
     * @param paraQuemEscolhido o "para quem" em lote, ou {@code null}
     */
    record Grupo(
            int indice,
            TipoLancamento tipo,
            String categoriaNaPlanilha,
            int quantidadeDeLinhas,
            Long categoriaEscolhida,
            Long paraQuemEscolhido) {
    }

    /**
     * O que importações anteriores já gravaram no banco.
     *
     * @param meses os meses de referência que já têm lançamentos com origem {@code IMPORTACAO}
     * @param saldoInicial já há um ajuste da reserva vindo do saldo inicial da planilha
     */
    record ImportacoesAnteriores(Set<YearMonth> meses, boolean saldoInicial) {

        static final ImportacoesAnteriores NENHUMA = new ImportacoesAnteriores(Set.of(), false);

        ImportacoesAnteriores {
            meses = Set.copyOf(meses);
        }
    }

    /** O saldo anterior ao mês mais antigo, gravado como o primeiro ajuste da reserva (RF18). */
    record AjusteInicial(LocalDate data, BigDecimal valor, String motivo) {
    }

    /**
     * @param origem onde a linha estava, para as mensagens de erro ("outubro.xlsx, linha 5 das despesas")
     */
    record LancamentoAImportar(String origem, DadosDoLancamento dados) {
    }

    /** Público para a página (Thymeleaf) poder chamá-lo, como os métodos de acesso de um record. */
    public boolean podeImportar() {
        return pendencias.isEmpty();
    }

    /**
     * As escolhas iniciais da prévia: o mês mais frequente nas datas de cada arquivo, as
     * categorias de mesmo nome e o "para quem" que vem do sufixo da categoria. O "para quem" em
     * lote começa vazio: o sistema nunca supõe a quem o lançamento se destina (RF13).
     *
     * @param mesPadrao o mês de um arquivo sem nenhuma data válida (o mês corrente)
     */
    static EscolhasDaImportacao sugerir(
            List<PlanilhaLida> planilhas,
            List<CategoriaCadastrada> categorias,
            List<DestinatarioCadastrado> destinatarios,
            YearMonth mesPadrao) {
        Map<Integer, YearMonth> meses = new HashMap<>();
        for (int indice = 0; indice < planilhas.size(); indice++) {
            meses.put(indice, mesMaisFrequente(planilhas.get(indice), mesPadrao));
        }

        List<CategoriaDaPlanilha> grupos = grupos(planilhas, destinatarios);
        Map<Integer, Long> categoriasEscolhidas = new HashMap<>();
        for (int indice = 0; indice < grupos.size(); indice++) {
            CategoriaDaPlanilha grupo = grupos.get(indice);
            int posicao = indice;
            categorias.stream()
                    .filter(categoria -> mesmoTipo(grupo.tipo(), categoria)
                            && ComparacaoDeNomes.iguais(categoria.nome(), grupo.nome()))
                    .findFirst()
                    .ifPresent(categoria -> categoriasEscolhidas.put(posicao, categoria.id()));
        }

        Map<Integer, Long> paraQuemDasLinhas = new HashMap<>();
        for (LinhaNumerada numerada : numerar(planilhas)) {
            Long pessoa = separarPessoa(numerada.linha().categoria(), destinatarios).destinatarioId();
            if (pessoa != null) {
                paraQuemDasLinhas.put(numerada.indice(), pessoa);
            }
        }
        return new EscolhasDaImportacao(meses, categoriasEscolhidas, Map.of(), paraQuemDasLinhas);
    }

    /** Monta a prévia com as escolhas atuais do usuário. */
    static PreviaDaImportacao montar(
            List<PlanilhaLida> planilhas,
            EscolhasDaImportacao escolhas,
            List<CategoriaCadastrada> categorias,
            List<DestinatarioCadastrado> destinatarios,
            ImportacoesAnteriores anteriores) {
        List<String> pendencias = new ArrayList<>();
        pendencias.addAll(pendenciasDosMeses(planilhas, escolhas, anteriores));
        AjusteInicial ajuste = anteriores.saldoInicial() ? null : ajusteInicial(planilhas, escolhas, pendencias);

        List<CategoriaDaPlanilha> categoriasDaPlanilha = grupos(planilhas, destinatarios);
        Map<Integer, Long> categoriaDoGrupo = categoriasValidas(categoriasDaPlanilha, escolhas, categorias);
        Set<Long> idsDosDestinatarios = destinatarios.stream()
                .map(DestinatarioCadastrado::id)
                .collect(Collectors.toSet());
        Function<Long, Long> destinatarioValido =
                id -> id != null && idsDosDestinatarios.contains(id) ? id : null;

        Map<Integer, List<Linha>> linhasDosArquivos = new LinkedHashMap<>();
        Map<Integer, Integer> linhasDosGrupos = new HashMap<>();
        List<LancamentoAImportar> lancamentos = new ArrayList<>();
        int linhasComImpedimento = 0;
        for (LinhaNumerada numerada : numerar(planilhas)) {
            LinhaDaPlanilha linha = numerada.linha();
            PlanilhaLida planilha = planilhas.get(numerada.indiceDoArquivo());
            YearMonth mes = escolhas.meses().get(numerada.indiceDoArquivo());
            List<String> avisos = new ArrayList<>();
            List<String> impedimentos = new ArrayList<>(linha.problemas());
            if (linha.descricao().isEmpty()) {
                impedimentos.add("Sem descrição.");
            }
            if (linha.categoria().isEmpty()) {
                impedimentos.add("Sem categoria.");
            }
            conferirData(linha.data(), mes, avisos, impedimentos);
            Matcher parcela = PARCELA_EM_TEXTO.matcher(linha.descricao());
            if (parcela.find()) {
                avisos.add("Parece uma parcela (\"" + parcela.group() + "\"): confira à mão depois de importar.");
            }

            Integer grupo = indiceDoGrupo(categoriasDaPlanilha, linha, destinatarios);
            if (grupo != null) {
                linhasDosGrupos.merge(grupo, 1, Integer::sum);
            }
            Long paraQuemDaLinha = destinatarioValido.apply(escolhas.paraQuemDasLinhas().get(numerada.indice()));
            Long paraQuemDoGrupo = grupo == null ? null : destinatarioValido.apply(escolhas.paraQuemDosGrupos().get(grupo));
            Long paraQuem = paraQuemDaLinha != null ? paraQuemDaLinha : paraQuemDoGrupo;
            if (paraQuem == null) {
                impedimentos.add("Escolha para quem.");
            }

            if (!impedimentos.isEmpty()) {
                linhasComImpedimento++;
            }
            Long categoriaId = grupo == null ? null : categoriaDoGrupo.get(grupo);
            if (impedimentos.isEmpty() && mes != null && categoriaId != null) {
                lancamentos.add(new LancamentoAImportar(
                        origem(planilha, linha),
                        new DadosDoLancamento(linha.tipo(), linha.valor(), linha.descricao(), categoriaId, paraQuem,
                                linha.data(), null, mes)));
            }
            linhasDosArquivos.computeIfAbsent(numerada.indiceDoArquivo(), indice -> new ArrayList<>())
                    .add(new Linha(
                            numerada.indice(),
                            linha.numeroDaLinha(),
                            linha.tipo(),
                            linha.data() == null ? "" : linha.data().format(DATA),
                            linha.valor() == null ? "" : ValorEmReais.formatar(linha.valor()),
                            linha.descricao(),
                            linha.categoria(),
                            paraQuemDaLinha,
                            avisos,
                            impedimentos));
        }

        List<Grupo> grupos = new ArrayList<>();
        for (int indice = 0; indice < categoriasDaPlanilha.size(); indice++) {
            CategoriaDaPlanilha categoria = categoriasDaPlanilha.get(indice);
            Long categoriaEscolhida = categoriaDoGrupo.get(indice);
            if (categoriaEscolhida == null) {
                pendencias.add("Escolha a categoria do sistema para \"" + categoria.nome() + "\" ("
                        + nomeDoTipo(categoria.tipo()) + ").");
            }
            grupos.add(new Grupo(indice, categoria.tipo(), categoria.nome(), linhasDosGrupos.getOrDefault(indice, 0),
                    categoriaEscolhida, destinatarioValido.apply(escolhas.paraQuemDosGrupos().get(indice))));
        }
        if (linhasComImpedimento == 1) {
            pendencias.add("1 linha não pode ser importada como está: veja os problemas abaixo.");
        } else if (linhasComImpedimento > 1) {
            pendencias.add(linhasComImpedimento + " linhas não podem ser importadas como estão: veja os problemas abaixo.");
        }

        List<Arquivo> arquivos = new ArrayList<>();
        for (int indice = 0; indice < planilhas.size(); indice++) {
            arquivos.add(new Arquivo(indice, planilhas.get(indice).nomeDoArquivo(), escolhas.meses().get(indice),
                    linhasDosArquivos.getOrDefault(indice, List.of())));
        }
        return new PreviaDaImportacao(arquivos, grupos, pendencias, ajuste, anteriores.saldoInicial(), lancamentos);
    }

    // ----- meses e saldo inicial -----

    /**
     * Todo arquivo precisa de um mês; dois arquivos não podem ser do mesmo mês; e um mês já
     * importado não pode ser importado de novo, porque os lançamentos ficariam duplicados.
     */
    private static List<String> pendenciasDosMeses(
            List<PlanilhaLida> planilhas, EscolhasDaImportacao escolhas, ImportacoesAnteriores anteriores) {
        List<String> pendencias = new ArrayList<>();
        Map<YearMonth, String> arquivoDoMes = new HashMap<>();
        for (int indice = 0; indice < planilhas.size(); indice++) {
            String nome = planilhas.get(indice).nomeDoArquivo();
            YearMonth mes = escolhas.meses().get(indice);
            if (mes == null) {
                pendencias.add("Informe o mês do arquivo " + nome + ".");
            } else if (arquivoDoMes.containsKey(mes)) {
                pendencias.add("Os arquivos " + arquivoDoMes.get(mes) + " e " + nome + " são do mesmo mês ("
                        + mes.format(MES_E_ANO) + ").");
            } else {
                arquivoDoMes.put(mes, nome);
            }
            if (mes != null && anteriores.meses().contains(mes)) {
                pendencias.add("O mês " + mes.format(MES_E_ANO) + " (" + nome + ") já foi importado: importá-lo de novo"
                        + " duplicaria os lançamentos. Tire o arquivo do envio.");
            }
        }
        return pendencias;
    }

    /**
     * O saldo inicial do mês mais antigo é o dinheiro que já existia antes da primeira planilha.
     * O ajuste é datado na véspera desse mês, para que a reserva no início dele seja exatamente
     * esse saldo. Nos meses seguintes, o saldo inicial é só o saldo final do mês anterior, que
     * já está nos lançamentos: gravá-lo contaria o mesmo dinheiro duas vezes (ERS, Apêndice C.3).
     */
    private static AjusteInicial ajusteInicial(
            List<PlanilhaLida> planilhas, EscolhasDaImportacao escolhas, List<String> pendencias) {
        Integer maisAntigo = null;
        for (int indice = 0; indice < planilhas.size(); indice++) {
            YearMonth mes = escolhas.meses().get(indice);
            if (mes != null && (maisAntigo == null || mes.isBefore(escolhas.meses().get(maisAntigo)))) {
                maisAntigo = indice;
            }
        }
        if (maisAntigo == null) {
            return null;
        }
        PlanilhaLida planilha = planilhas.get(maisAntigo);
        if (planilha.problemaNoSaldoInicial() != null) {
            pendencias.add(planilha.nomeDoArquivo() + ": " + planilha.problemaNoSaldoInicial());
            return null;
        }
        BigDecimal saldo = planilha.saldoInicial();
        if (saldo == null || saldo.signum() == 0) {
            return null; // um ajuste de zero não ajustaria nada
        }
        YearMonth mes = escolhas.meses().get(maisAntigo);
        return new AjusteInicial(mes.atDay(1).minusDays(1), saldo,
                MOTIVO_DO_SALDO_INICIAL + " (antes de " + mes.format(MES_E_ANO) + ")");
    }

    private static YearMonth mesMaisFrequente(PlanilhaLida planilha, YearMonth mesPadrao) {
        Map<YearMonth, Long> contagem = planilha.linhas().stream()
                .filter(linha -> linha.data() != null)
                .collect(Collectors.groupingBy(linha -> YearMonth.from(linha.data()), Collectors.counting()));
        // O maior número de linhas; num empate, o mês mais antigo, para a sugestão ser sempre a mesma.
        return contagem.entrySet().stream()
                .max(Map.Entry.<YearMonth, Long>comparingByValue()
                        .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .map(Map.Entry::getKey)
                .orElse(mesPadrao);
    }

    private static void conferirData(LocalDate data, YearMonth mes, List<String> avisos, List<String> impedimentos) {
        if (data == null || mes == null) {
            return;
        }
        YearMonth mesDaData = YearMonth.from(data);
        if (mesDaData.isAfter(mes)) {
            impedimentos.add("A data é posterior ao mês do arquivo (" + mes.format(MES_E_ANO) + "): corrija na"
                    + " planilha, porque o mês de referência não pode ser anterior ao da compra.");
        } else if (mesDaData.isBefore(mes)) {
            avisos.add("A data está fora do mês do arquivo (" + mes.format(MES_E_ANO) + ").");
        }
    }

    // ----- categorias da planilha e pessoas -----

    /** Uma categoria da planilha, já sem a pessoa do sufixo. */
    private record CategoriaDaPlanilha(TipoLancamento tipo, String nome) {
    }

    /** A categoria sem o sufixo e o destinatário do sufixo, ou {@code null} se não houver pessoa. */
    private record CategoriaEPessoa(String categoria, Long destinatarioId) {
    }

    /** Uma linha com a posição dela na prévia: a do arquivo e a da linha entre todas as linhas. */
    private record LinhaNumerada(int indiceDoArquivo, int indice, LinhaDaPlanilha linha) {
    }

    private static List<LinhaNumerada> numerar(List<PlanilhaLida> planilhas) {
        List<LinhaNumerada> numeradas = new ArrayList<>();
        for (int arquivo = 0; arquivo < planilhas.size(); arquivo++) {
            for (LinhaDaPlanilha linha : planilhas.get(arquivo).linhas()) {
                numeradas.add(new LinhaNumerada(arquivo, numeradas.size(), linha));
            }
        }
        return numeradas;
    }

    /**
     * As categorias da planilha, sem repetição: primeiro as de despesa, depois as de receita, cada
     * parte em ordem alfabética. A ordem é sempre a mesma para as mesmas planilhas, porque a
     * posição de cada uma é a chave das escolhas.
     */
    private static List<CategoriaDaPlanilha> grupos(
            List<PlanilhaLida> planilhas, List<DestinatarioCadastrado> destinatarios) {
        // O TreeSet com o Collator trata "Alimentação" e "alimentacao" como o mesmo nome.
        Set<String> despesas = new TreeSet<>(ComparacaoDeNomes.ordemAlfabetica());
        Set<String> receitas = new TreeSet<>(ComparacaoDeNomes.ordemAlfabetica());
        for (PlanilhaLida planilha : planilhas) {
            for (LinhaDaPlanilha linha : planilha.linhas()) {
                if (!linha.categoria().isEmpty()) {
                    String categoria = separarPessoa(linha.categoria(), destinatarios).categoria();
                    (linha.tipo() == TipoLancamento.DESPESA ? despesas : receitas).add(categoria);
                }
            }
        }
        List<CategoriaDaPlanilha> grupos = new ArrayList<>();
        despesas.forEach(nome -> grupos.add(new CategoriaDaPlanilha(TipoLancamento.DESPESA, nome)));
        receitas.forEach(nome -> grupos.add(new CategoriaDaPlanilha(TipoLancamento.RECEITA, nome)));
        return grupos;
    }

    private static Integer indiceDoGrupo(
            List<CategoriaDaPlanilha> grupos, LinhaDaPlanilha linha, List<DestinatarioCadastrado> destinatarios) {
        if (linha.categoria().isEmpty()) {
            return null;
        }
        String categoria = separarPessoa(linha.categoria(), destinatarios).categoria();
        for (int indice = 0; indice < grupos.size(); indice++) {
            CategoriaDaPlanilha grupo = grupos.get(indice);
            if (grupo.tipo() == linha.tipo() && ComparacaoDeNomes.iguais(grupo.nome(), categoria)) {
                return indice;
            }
        }
        return null;
    }

    /**
     * "Moto MT" → Moto + Marco; "Pessoal Ana" → Pessoal + Ana (ERS, Apêndice A). A última palavra
     * é uma pessoa quando coincide com o nome de um destinatário ou com a marcação dele sem o
     * {@code @}. Uma categoria de uma palavra só ("Casa") nunca tem sufixo.
     */
    private static CategoriaEPessoa separarPessoa(String categoria, List<DestinatarioCadastrado> destinatarios) {
        int ultimoEspaco = categoria.lastIndexOf(' ');
        if (ultimoEspaco < 0) {
            return new CategoriaEPessoa(categoria, null);
        }
        String sufixo = categoria.substring(ultimoEspaco + 1);
        for (DestinatarioCadastrado destinatario : destinatarios) {
            if (ComparacaoDeNomes.iguais(sufixo, destinatario.nome())
                    || ComparacaoDeNomes.iguais("@" + sufixo, destinatario.marcacaoBot())) {
                return new CategoriaEPessoa(categoria.substring(0, ultimoEspaco).strip(), destinatario.id());
            }
        }
        return new CategoriaEPessoa(categoria, null);
    }

    /** Só vale a escolha de uma categoria que existe e é do mesmo tipo da linha. */
    private static Map<Integer, Long> categoriasValidas(
            List<CategoriaDaPlanilha> grupos, EscolhasDaImportacao escolhas, List<CategoriaCadastrada> categorias) {
        Map<Long, CategoriaCadastrada> porId = categorias.stream()
                .collect(Collectors.toMap(CategoriaCadastrada::id, Function.identity()));
        Map<Integer, Long> validas = new HashMap<>();
        escolhas.categorias().forEach((grupo, categoriaId) -> {
            CategoriaCadastrada categoria = porId.get(categoriaId);
            if (grupo >= 0 && grupo < grupos.size() && categoria != null && mesmoTipo(grupos.get(grupo).tipo(), categoria)) {
                validas.put(grupo, categoriaId);
            }
        });
        return validas;
    }

    private static boolean mesmoTipo(TipoLancamento tipo, CategoriaCadastrada categoria) {
        return (tipo == TipoLancamento.DESPESA) == (categoria.tipo() == TipoCategoria.DESPESA);
    }

    private static String nomeDoTipo(TipoLancamento tipo) {
        return tipo == TipoLancamento.RECEITA ? "receita" : "despesa";
    }

    private static String origem(PlanilhaLida planilha, LinhaDaPlanilha linha) {
        return planilha.nomeDoArquivo() + ", linha " + linha.numeroDaLinha()
                + (linha.tipo() == TipoLancamento.DESPESA ? " das despesas" : " da renda");
    }
}
