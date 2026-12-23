package com.marcotulio.financeiro.web;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;

/**
 * O que o usuário escolhe na prévia da importação (RF11). As chaves são posições na prévia: o
 * arquivo, a categoria da planilha (grupo) e a linha, contadas a partir de zero.
 *
 * <p>Escolha que falta simplesmente não está no mapa. Quem decide se falta algo é a
 * {@link PreviaDaImportacao}.
 *
 * @param meses o mês de cada arquivo (ERS, Apêndice C.1)
 * @param categorias a categoria do sistema para cada categoria da planilha
 * @param paraQuemDosGrupos o "para quem" em lote, para as linhas da categoria sem pessoa
 * @param paraQuemDasLinhas o "para quem" de cada linha, que prevalece sobre o lote
 */
record EscolhasDaImportacao(
        Map<Integer, YearMonth> meses,
        Map<Integer, Long> categorias,
        Map<Integer, Long> paraQuemDosGrupos,
        Map<Integer, Long> paraQuemDasLinhas) {

    static final String MES = "mes-";
    static final String CATEGORIA = "categoria-";
    static final String PARA_QUEM_DO_GRUPO = "paraQuemDoGrupo-";
    static final String PARA_QUEM_DA_LINHA = "paraQuemDaLinha-";

    EscolhasDaImportacao {
        meses = Map.copyOf(meses);
        categorias = Map.copyOf(categorias);
        paraQuemDosGrupos = Map.copyOf(paraQuemDosGrupos);
        paraQuemDasLinhas = Map.copyOf(paraQuemDasLinhas);
    }

    /**
     * Lê as escolhas dos campos do formulário da prévia, cujos nomes levam a posição depois do
     * prefixo: {@code mes-0}, {@code categoria-3}, {@code paraQuemDaLinha-57}. Campo vazio ou com
     * texto inválido conta como não escolhido.
     */
    static EscolhasDaImportacao dosCampos(Map<String, String> campos) {
        Map<Integer, YearMonth> meses = new HashMap<>();
        Map<Integer, Long> categorias = new HashMap<>();
        Map<Integer, Long> paraQuemDosGrupos = new HashMap<>();
        Map<Integer, Long> paraQuemDasLinhas = new HashMap<>();
        campos.forEach((nome, valor) -> {
            if (nome.startsWith(MES)) {
                guardar(meses, nome.substring(MES.length()), mes(valor));
            } else if (nome.startsWith(CATEGORIA)) {
                guardar(categorias, nome.substring(CATEGORIA.length()), id(valor));
            } else if (nome.startsWith(PARA_QUEM_DO_GRUPO)) {
                guardar(paraQuemDosGrupos, nome.substring(PARA_QUEM_DO_GRUPO.length()), id(valor));
            } else if (nome.startsWith(PARA_QUEM_DA_LINHA)) {
                guardar(paraQuemDasLinhas, nome.substring(PARA_QUEM_DA_LINHA.length()), id(valor));
            }
        });
        return new EscolhasDaImportacao(meses, categorias, paraQuemDosGrupos, paraQuemDasLinhas);
    }

    private static <T> void guardar(Map<Integer, T> escolhas, String posicao, T valor) {
        Integer indice = inteiro(posicao);
        if (indice != null && valor != null) {
            escolhas.put(indice, valor);
        }
    }

    /** O {@code <input type="month">} envia o mês no padrão ISO: {@code 2026-10}. */
    private static YearMonth mes(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : YearMonth.parse(texto.strip());
        } catch (DateTimeParseException invalido) {
            return null;
        }
    }

    private static Long id(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : Long.valueOf(texto.strip());
        } catch (NumberFormatException invalido) {
            return null;
        }
    }

    private static Integer inteiro(String texto) {
        try {
            return Integer.valueOf(texto);
        } catch (NumberFormatException invalido) {
            return null;
        }
    }
}
