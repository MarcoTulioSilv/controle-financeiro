package com.marcotulio.financeiro.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Leitura das escolhas da prévia a partir dos campos do formulário. */
class EscolhasDaImportacaoTest {

    @Test
    void leAsEscolhasPelaPosicaoDepoisDoPrefixo() {
        // Arrange
        Map<String, String> campos = Map.of(
                "mes-0", "2026-10",
                "categoria-3", "12",
                "paraQuemDoGrupo-3", "2",
                "paraQuemDaLinha-57", "1",
                "_csrf", "token",
                "acao", "importar");

        // Act
        EscolhasDaImportacao escolhas = EscolhasDaImportacao.dosCampos(campos);

        // Assert
        assertThat(escolhas.meses()).containsExactly(Map.entry(0, YearMonth.of(2026, 10)));
        assertThat(escolhas.categorias()).containsExactly(Map.entry(3, 12L));
        assertThat(escolhas.paraQuemDosGrupos()).containsExactly(Map.entry(3, 2L));
        assertThat(escolhas.paraQuemDasLinhas()).containsExactly(Map.entry(57, 1L));
    }

    @Test
    void campoVazioOuInvalidoContaComoNaoEscolhido() {
        // Arrange
        Map<String, String> campos = Map.of(
                "mes-0", "",
                "mes-1", "outubro",
                "categoria-0", "abc",
                "categoria-x", "12",
                "paraQuemDaLinha-0", " ");

        // Act
        EscolhasDaImportacao escolhas = EscolhasDaImportacao.dosCampos(campos);

        // Assert
        assertThat(escolhas.meses()).isEmpty();
        assertThat(escolhas.categorias()).isEmpty();
        assertThat(escolhas.paraQuemDasLinhas()).isEmpty();
    }
}
