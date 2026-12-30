package com.marcotulio.financeiro.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

/**
 * Transforma o envio de arquivos fora dos limites numa mensagem na tela de envio (RF11).
 *
 * <p>Sem este filtro, um envio grande demais ou com arquivos demais é recusado pelo Tomcat ao ler
 * o corpo da requisição. Quem primeiro lê o corpo é o filtro de CSRF do Spring Security, que
 * procura o token: o token se perde junto com os arquivos, e o navegador recebe 403 ou 413, sem
 * explicação.
 *
 * <p>Este filtro roda antes do Spring Security e lê o corpo primeiro. Se o Tomcat recusar,
 * redireciona para a tela de envio, que mostra os limites. O redirecionamento só leva a uma
 * página de leitura: nada é gravado sem passar pelo login e pelo CSRF. Se a leitura der certo, as
 * partes ficam guardadas na requisição, e o resto da cadeia as usa sem ler o corpo de novo.
 */
class FiltroDoEnvioDeArquivos extends OncePerRequestFilter {

    /** Um destino fixo: o redirecionamento nunca depende do que veio na requisição. */
    private static final String TELA_DE_ENVIO_COM_O_LIMITE = "/importacao?limite";

    /** Só para perguntar se a requisição é um envio de arquivos, com a mesma regra do Spring MVC. */
    private final StandardServletMultipartResolver resolvedor = new StandardServletMultipartResolver();

    @Override
    protected void doFilterInternal(HttpServletRequest requisicao, HttpServletResponse resposta, FilterChain cadeia)
            throws ServletException, IOException {
        if ("POST".equals(requisicao.getMethod()) && resolvedor.isMultipart(requisicao)) {
            try {
                requisicao.getParts();
            } catch (IllegalStateException | IOException | ServletException foraDosLimites) {
                // O Tomcat recusa os limites com IllegalStateException; as outras cobrem um corpo malformado.
                resposta.sendRedirect(TELA_DE_ENVIO_COM_O_LIMITE);
                return;
            }
        }
        cadeia.doFilter(requisicao, resposta);
    }
}
