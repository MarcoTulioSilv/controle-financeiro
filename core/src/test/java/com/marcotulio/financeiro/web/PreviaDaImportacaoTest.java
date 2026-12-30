package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.marcotulio.financeiro.cadastro.CategoriaCadastrada;
import com.marcotulio.financeiro.cadastro.DestinatarioCadastrado;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.lancamento.DadosDoLancamento;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A prévia da importação (RF11): mapeamento das categorias, "para quem" (RF13), sinalizações e o
 * saldo inicial (RF18). Teste puro: as planilhas já chegam lidas, sem Excel, sem Spring e sem banco.
 */
class PreviaDaImportacaoTest {

    private static final YearMonth OUT_2026 = YearMonth.of(2026, 10);
    private static final YearMonth NOV_2026 = YearMonth.of(2026, 11);
    private static final YearMonth MES_PADRAO = YearMonth.of(2026, 12);

    private static final long ALIMENTACAO = 1;
    private static final long MOTO = 2;
    private static final long PESSOAL = 3;
    private static final long DIVIDAS = 4;
    private static final long BICOS = 10;
    private static final long EMPRESA_ANTERIOR = 12;

    private static final long MARCO = 1;
    private static final long ANA = 2;
    private static final long CASA = 3;

    private static final List<CategoriaCadastrada> CATEGORIAS = List.of(
            new CategoriaCadastrada(ALIMENTACAO, "Alimentação", TipoCategoria.DESPESA, true),
            new CategoriaCadastrada(MOTO, "Moto", TipoCategoria.DESPESA, true),
            new CategoriaCadastrada(PESSOAL, "Pessoal", TipoCategoria.DESPESA, true),
            new CategoriaCadastrada(DIVIDAS, "Dívidas", TipoCategoria.DESPESA, true),
            new CategoriaCadastrada(BICOS, "Bicos", TipoCategoria.RECEITA, true),
            new CategoriaCadastrada(EMPRESA_ANTERIOR, "Empresa Anterior", TipoCategoria.RECEITA, false));

    private static final List<DestinatarioCadastrado> DESTINATARIOS = List.of(
            new DestinatarioCadastrado(MARCO, "Marco", "@mt", true),
            new DestinatarioCadastrado(ANA, "Ana", "@ana", true),
            new DestinatarioCadastrado(CASA, "Casa", "@casa", true));

    // ----- sugestões iniciais -----

    @Test
    void sugereOMesMaisFrequenteNasDatasDoArquivo() {
        // Arrange: uma compra de setembro lançada na planilha de outubro
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, LocalDate.of(2026, 9, 28), "10.00", "Pão", "Alimentação"),
                despesa(6, LocalDate.of(2026, 10, 2), "10.00", "Pão", "Alimentação"),
                despesa(7, LocalDate.of(2026, 10, 9), "10.00", "Pão", "Alimentação"));

        // Act
        EscolhasDaImportacao escolhas = sugerir(planilha);

        // Assert
        assertThat(escolhas.meses()).containsEntry(0, OUT_2026);
    }

    @Test
    void semNenhumaDataValidaSugereOMesPadrao() {
        // Arrange
        PlanilhaLida planilha = planilha("vazia.xlsx", null);

        // Act
        EscolhasDaImportacao escolhas = sugerir(planilha);

        // Assert
        assertThat(escolhas.meses()).containsEntry(0, MES_PADRAO);
    }

    @Test
    void categoriaComOMesmoNomeJaVemEscolhidaIgnorandoAcentosEMaiusculasMesmoInativa() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "10.00", "Pão", "alimentacao"),
                renda(5, dia(5), "100.00", "Acerto", "Empresa Anterior"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(previa.grupos())
                .extracting(PreviaDaImportacao.Grupo::categoriaNaPlanilha, PreviaDaImportacao.Grupo::categoriaEscolhida)
                .containsExactly(
                        tuple("alimentacao", ALIMENTACAO),
                        tuple("Empresa Anterior", EMPRESA_ANTERIOR));
    }

    @Test
    void categoriaComPessoaNoSufixoViraCategoriaMaisParaQuem() {
        // Arrange: a pessoa vem pela marcação ("MT" = @mt) ou pelo nome ("Ana")
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "50.00", "Gasolina", "Moto MT"),
                despesa(6, dia(4), "30.00", "Unha", "Pessoal Ana"),
                despesa(7, dia(5), "40.00", "Óleo", "Moto Ana"),
                renda(5, dia(6), "200.00", "Bolo", "Bicos Ana"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(previa.grupos()).extracting(PreviaDaImportacao.Grupo::categoriaNaPlanilha)
                .containsExactly("Moto", "Pessoal", "Bicos");
        assertThat(previa.lancamentos()).extracting(lancamento -> lancamento.dados().categoriaId(),
                        lancamento -> lancamento.dados().destinatarioId())
                .containsExactly(
                        tuple(MOTO, MARCO),
                        tuple(PESSOAL, ANA),
                        tuple(MOTO, ANA),
                        tuple(BICOS, ANA));
        assertThat(previa.podeImportar()).isTrue();
    }

    @Test
    void categoriaDeUmaPalavraSoNaoTemPessoaNoSufixo() {
        // Arrange: "Casa" é uma categoria, e não a categoria vazia para a Casa
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "80.00", "Lâmpada", "Casa"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(previa.grupos()).extracting(PreviaDaImportacao.Grupo::categoriaNaPlanilha).containsExactly("Casa");
        assertThat(linha(previa, 0).paraQuemEscolhido()).isNull();
    }

    // ----- mapeamento de categorias -----

    @Test
    void categoriaSemCorrespondenciaImpedeAImportacaoAteSerMapeada() {
        // Arrange: "Débito" foi renomeada para Dívidas (ERS, Apêndice A)
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "106.18", "Celular", "Débito"));
        EscolhasDaImportacao sugeridas = sugerir(planilha);

        // Act
        PreviaDaImportacao semMapear = montar(List.of(planilha), comParaQuemNoGrupo(sugeridas, 0, CASA));
        PreviaDaImportacao mapeada = montar(List.of(planilha),
                comCategoria(comParaQuemNoGrupo(sugeridas, 0, CASA), 0, DIVIDAS));

        // Assert
        assertThat(semMapear.podeImportar()).isFalse();
        assertThat(semMapear.pendencias()).contains("Escolha a categoria do sistema para \"Débito\" (despesa).");
        assertThat(mapeada.podeImportar()).isTrue();
        assertThat(mapeada.lancamentos().getFirst().dados().categoriaId()).isEqualTo(DIVIDAS);
    }

    @Test
    void categoriaDeOutroTipoNaoValeComoMapeamento() {
        // Arrange: Bicos é de receita, e a linha é uma despesa
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Padaria"));
        EscolhasDaImportacao escolhas = comCategoria(comParaQuemNoGrupo(sugerir(planilha), 0, CASA), 0, BICOS);

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), escolhas);

        // Assert
        assertThat(previa.podeImportar()).isFalse();
        assertThat(previa.grupos().getFirst().categoriaEscolhida()).isNull();
    }

    // ----- para quem -----

    @Test
    void linhaSemPessoaExigeAEscolhaDoParaQuem() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Alimentação"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(previa.podeImportar()).isFalse();
        assertThat(linha(previa, 0).impedimentos()).containsExactly("Escolha para quem.");
    }

    @Test
    void paraQuemEmLoteValeParaTodasAsLinhasDaCategoriaSemPessoa() {
        // Arrange: todas as linhas de Alimentação → Casa
        PlanilhaLida outubro = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "10.00", "Pão", "Alimentação"),
                despesa(6, dia(4), "20.00", "Leite", "Alimentação"));
        PlanilhaLida novembro = planilha("novembro.xlsx", null,
                despesa(5, LocalDate.of(2026, 11, 2), "30.00", "Feira", "Alimentação"));
        List<PlanilhaLida> planilhas = List.of(outubro, novembro);
        EscolhasDaImportacao escolhas = comParaQuemNoGrupo(sugerir(planilhas), 0, CASA);

        // Act
        PreviaDaImportacao previa = montar(planilhas, escolhas);

        // Assert
        assertThat(previa.podeImportar()).isTrue();
        assertThat(previa.lancamentos()).extracting(lancamento -> lancamento.dados().destinatarioId())
                .containsExactly(CASA, CASA, CASA);
    }

    @Test
    void escolhaDaLinhaPrevaleceSobreOLote() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "10.00", "Pão", "Alimentação"),
                despesa(6, dia(4), "20.00", "Lanche", "Alimentação"));
        EscolhasDaImportacao escolhas = comParaQuemNaLinha(comParaQuemNoGrupo(sugerir(planilha), 0, CASA), 1, ANA);

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), escolhas);

        // Assert
        assertThat(previa.lancamentos()).extracting(lancamento -> lancamento.dados().destinatarioId())
                .containsExactly(CASA, ANA);
    }

    // ----- sinalizações -----

    @Test
    void parcelaDescritaEmTextoEhSinalizadaSemImpedir() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "106.18", "11 de 16 celular", "Pessoal MT"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(linha(previa, 0).avisos())
                .containsExactly("Parece uma parcela (\"11 de 16\"): confira à mão depois de importar.");
        assertThat(previa.podeImportar()).isTrue();
    }

    @Test
    void dataAnteriorAoMesDoArquivoEhSinalizadaEContinuaNoMesDoArquivo() {
        // Arrange: 2025 numa planilha de 2026
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"),
                despesa(6, dia(4), "10.00", "Pão", "Pessoal MT"),
                despesa(7, LocalDate.of(2025, 10, 4), "10.00", "Pão", "Pessoal MT"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(linha(previa, 2).avisos()).containsExactly("A data está fora do mês do arquivo (10/2026).");
        assertThat(previa.podeImportar()).isTrue();
        assertThat(previa.lancamentos().get(2).dados().mesReferenciaInformado()).isEqualTo(OUT_2026);
    }

    @Test
    void dataPosteriorAoMesDoArquivoImpedeAImportacao() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"),
                despesa(6, dia(4), "10.00", "Pão", "Pessoal MT"),
                despesa(7, LocalDate.of(2026, 11, 1), "10.00", "Pão", "Pessoal MT"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(linha(previa, 2).impedimentos()).containsExactly(
                "A data é posterior ao mês do arquivo (10/2026): corrija na planilha, porque o mês de"
                        + " referência não pode ser anterior ao da compra.");
        assertThat(previa.podeImportar()).isFalse();
        assertThat(previa.pendencias()).contains("1 linha não pode ser importada como está: veja os problemas abaixo.");
    }

    @Test
    void problemasDeLeituraSemDescricaoOuSemCategoriaImpedemAImportacao() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null,
                new LinhaDaPlanilha(5, TipoLancamento.DESPESA, null, new BigDecimal("10.00"), "Pão",
                        "Pessoal MT", List.of("Sem data.")),
                despesa(6, dia(4), "10.00", "", "Pessoal MT"),
                despesa(7, dia(4), "10.00", "Pão", ""));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(linha(previa, 0).impedimentos()).containsExactly("Sem data.");
        assertThat(linha(previa, 1).impedimentos()).containsExactly("Sem descrição.");
        assertThat(linha(previa, 2).impedimentos()).containsExactly("Sem categoria.", "Escolha para quem.");
        assertThat(previa.pendencias()).contains("3 linhas não podem ser importadas como estão: veja os problemas abaixo.");
        assertThat(previa.lancamentos()).isEmpty();
    }

    // ----- meses dos arquivos -----

    @Test
    void lancamentoUsaOMesDoArquivoComoMesDeReferenciaInformado() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "150.00", "Mercado", "Pessoal MT"));

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), sugerir(planilha));

        // Assert
        assertThat(previa.lancamentos()).containsExactly(new PreviaDaImportacao.LancamentoAImportar(
                "outubro.xlsx, linha 5 das despesas",
                new DadosDoLancamento(TipoLancamento.DESPESA, new BigDecimal("150.00"), "Mercado", PESSOAL, MARCO,
                        dia(3), null, OUT_2026)));
    }

    @Test
    void mesNaoInformadoImpedeAImportacao() {
        // Arrange
        PlanilhaLida planilha = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));
        EscolhasDaImportacao sugeridas = sugerir(planilha);
        Map<Integer, YearMonth> semMes = new HashMap<>();
        EscolhasDaImportacao escolhas = new EscolhasDaImportacao(
                semMes, sugeridas.categorias(), sugeridas.paraQuemDosGrupos(), sugeridas.paraQuemDasLinhas());

        // Act
        PreviaDaImportacao previa = montar(List.of(planilha), escolhas);

        // Assert
        assertThat(previa.podeImportar()).isFalse();
        assertThat(previa.pendencias()).containsExactly("Informe o mês do arquivo outubro.xlsx.");
    }

    @Test
    void doisArquivosDoMesmoMesImpedemAImportacao() {
        // Arrange
        PlanilhaLida outubro = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));
        PlanilhaLida copia = planilha("outubro (1).xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));

        // Act
        PreviaDaImportacao previa = montar(List.of(outubro, copia), sugerir(List.of(outubro, copia)));

        // Assert
        assertThat(previa.pendencias())
                .containsExactly("Os arquivos outubro.xlsx e outubro (1).xlsx são do mesmo mês (10/2026).");
    }

    @Test
    void mesJaImportadoAntesImpedeAImportacao() {
        // Arrange: outubro já tem lançamentos com origem IMPORTACAO; novembro, não
        PlanilhaLida outubro = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));
        PlanilhaLida novembro = planilha("novembro.xlsx", null,
                despesa(5, LocalDate.of(2026, 11, 3), "10.00", "Pão", "Pessoal MT"));
        List<PlanilhaLida> planilhas = List.of(outubro, novembro);
        PreviaDaImportacao.ImportacoesAnteriores anteriores =
                new PreviaDaImportacao.ImportacoesAnteriores(Set.of(OUT_2026), false);

        // Act
        PreviaDaImportacao previa = montar(planilhas, sugerir(planilhas), anteriores);

        // Assert
        assertThat(previa.podeImportar()).isFalse();
        assertThat(previa.pendencias()).containsExactly("O mês 10/2026 (outubro.xlsx) já foi importado:"
                + " importá-lo de novo duplicaria os lançamentos. Tire o arquivo do envio.");
    }

    // ----- saldo inicial (RF18) -----

    @Test
    void saldoInicialNaoEhRepetidoSeJaHouverUmVindoDeImportacao() {
        // Arrange: outubro foi importado antes; agora chega novembro, com o L8 = saldo final de outubro
        PlanilhaLida novembro = planilha("novembro.xlsx", new BigDecimal("1800.00"),
                despesa(5, LocalDate.of(2026, 11, 3), "10.00", "Pão", "Pessoal MT"));
        PreviaDaImportacao.ImportacoesAnteriores anteriores =
                new PreviaDaImportacao.ImportacoesAnteriores(Set.of(OUT_2026), true);

        // Act
        PreviaDaImportacao previa = montar(List.of(novembro), sugerir(novembro), anteriores);

        // Assert
        assertThat(previa.ajusteInicial()).isNull();
        assertThat(previa.saldoInicialJaImportado()).isTrue();
        assertThat(previa.podeImportar()).isTrue();
    }

    @Test
    void soOSaldoInicialDoMesMaisAntigoViraAjusteDaReservaNaVesperaDoMes() {
        // Arrange: enviado fora de ordem; o L8 de novembro é só o saldo final de outubro
        PlanilhaLida novembro = planilha("novembro.xlsx", new BigDecimal("1800.00"),
                despesa(5, LocalDate.of(2026, 11, 3), "10.00", "Pão", "Pessoal MT"));
        PlanilhaLida outubro = planilha("outubro.xlsx", new BigDecimal("1500.00"),
                despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));
        List<PlanilhaLida> planilhas = List.of(novembro, outubro);

        // Act
        PreviaDaImportacao previa = montar(planilhas, sugerir(planilhas));

        // Assert
        assertThat(previa.ajusteInicial()).isEqualTo(new PreviaDaImportacao.AjusteInicial(
                LocalDate.of(2026, 9, 30), new BigDecimal("1500.00"), "Saldo inicial da planilha (antes de 10/2026)"));
        assertThat(previa.arquivos()).extracting(PreviaDaImportacao.Arquivo::mes).containsExactly(NOV_2026, OUT_2026);
    }

    @Test
    void saldoInicialVazioOuZeroNaoGeraAjuste() {
        // Arrange
        PlanilhaLida vazio = planilha("outubro.xlsx", null, despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));
        PlanilhaLida zero = planilha("outubro.xlsx", new BigDecimal("0.00"),
                despesa(5, dia(3), "10.00", "Pão", "Pessoal MT"));

        // Act
        PreviaDaImportacao semSaldo = montar(List.of(vazio), sugerir(vazio));
        PreviaDaImportacao saldoZero = montar(List.of(zero), sugerir(zero));

        // Assert
        assertThat(semSaldo.ajusteInicial()).isNull();
        assertThat(saldoZero.ajusteInicial()).isNull();
        assertThat(saldoZero.podeImportar()).isTrue();
    }

    @Test
    void saldoInicialInvalidoSoImpedeNoMesMaisAntigo() {
        // Arrange
        PlanilhaLida outubro = new PlanilhaLida("outubro.xlsx", null, "O saldo inicial (Resumo!L8) não é uma"
                + " célula numérica: \"mil\".", List.of(despesa(5, dia(3), "10.00", "Pão", "Pessoal MT")));
        PlanilhaLida novembro = new PlanilhaLida("novembro.xlsx", null, "O saldo inicial (Resumo!L8) não é uma"
                + " célula numérica: \"mil\".",
                List.of(despesa(5, LocalDate.of(2026, 11, 3), "10.00", "Pão", "Pessoal MT")));
        List<PlanilhaLida> planilhas = List.of(outubro, novembro);

        // Act
        PreviaDaImportacao previa = montar(planilhas, sugerir(planilhas));

        // Assert
        assertThat(previa.pendencias()).containsExactly(
                "outubro.xlsx: O saldo inicial (Resumo!L8) não é uma célula numérica: \"mil\".");
    }

    // ----- apoio -----

    private static LocalDate dia(int dia) {
        return LocalDate.of(2026, 10, dia);
    }

    private static LinhaDaPlanilha despesa(int numero, LocalDate data, String valor, String descricao, String categoria) {
        return new LinhaDaPlanilha(numero, TipoLancamento.DESPESA, data, new BigDecimal(valor), descricao, categoria,
                List.of());
    }

    private static LinhaDaPlanilha renda(int numero, LocalDate data, String valor, String descricao, String categoria) {
        return new LinhaDaPlanilha(numero, TipoLancamento.RECEITA, data, new BigDecimal(valor), descricao, categoria,
                List.of());
    }

    private static PlanilhaLida planilha(String nome, BigDecimal saldoInicial, LinhaDaPlanilha... linhas) {
        return new PlanilhaLida(nome, saldoInicial, null, List.of(linhas));
    }

    private static EscolhasDaImportacao sugerir(PlanilhaLida planilha) {
        return sugerir(List.of(planilha));
    }

    private static EscolhasDaImportacao sugerir(List<PlanilhaLida> planilhas) {
        return PreviaDaImportacao.sugerir(planilhas, CATEGORIAS, DESTINATARIOS, MES_PADRAO);
    }

    private static PreviaDaImportacao montar(List<PlanilhaLida> planilhas, EscolhasDaImportacao escolhas) {
        return montar(planilhas, escolhas, PreviaDaImportacao.ImportacoesAnteriores.NENHUMA);
    }

    private static PreviaDaImportacao montar(
            List<PlanilhaLida> planilhas, EscolhasDaImportacao escolhas, PreviaDaImportacao.ImportacoesAnteriores anteriores) {
        return PreviaDaImportacao.montar(planilhas, escolhas, CATEGORIAS, DESTINATARIOS, anteriores);
    }

    private static PreviaDaImportacao.Linha linha(PreviaDaImportacao previa, int indice) {
        return previa.arquivos().stream().flatMap(arquivo -> arquivo.linhas().stream())
                .filter(linha -> linha.indice() == indice)
                .findFirst()
                .orElseThrow();
    }

    private static EscolhasDaImportacao comCategoria(EscolhasDaImportacao escolhas, int grupo, long categoriaId) {
        Map<Integer, Long> categorias = new HashMap<>(escolhas.categorias());
        categorias.put(grupo, categoriaId);
        return new EscolhasDaImportacao(
                escolhas.meses(), categorias, escolhas.paraQuemDosGrupos(), escolhas.paraQuemDasLinhas());
    }

    private static EscolhasDaImportacao comParaQuemNoGrupo(EscolhasDaImportacao escolhas, int grupo, long destinatarioId) {
        Map<Integer, Long> paraQuem = new HashMap<>(escolhas.paraQuemDosGrupos());
        paraQuem.put(grupo, destinatarioId);
        return new EscolhasDaImportacao(escolhas.meses(), escolhas.categorias(), paraQuem, escolhas.paraQuemDasLinhas());
    }

    private static EscolhasDaImportacao comParaQuemNaLinha(EscolhasDaImportacao escolhas, int linha, long destinatarioId) {
        Map<Integer, Long> paraQuem = new HashMap<>(escolhas.paraQuemDasLinhas());
        paraQuem.put(linha, destinatarioId);
        return new EscolhasDaImportacao(escolhas.meses(), escolhas.categorias(), escolhas.paraQuemDosGrupos(), paraQuem);
    }
}
