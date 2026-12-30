package com.marcotulio.financeiro.web;

import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registra o {@link FiltroDoEnvioDeArquivos} só para o envio da importação, antes do Spring Security. */
@Configuration
class ConfiguracaoDoEnvioDeArquivos {

    @Bean
    FilterRegistrationBean<FiltroDoEnvioDeArquivos> filtroDoEnvioDeArquivos() {
        FilterRegistrationBean<FiltroDoEnvioDeArquivos> registro =
                new FilterRegistrationBean<>(new FiltroDoEnvioDeArquivos());
        registro.addUrlPatterns("/importacao");
        // Um número menor roda antes: logo antes do filtro do Spring Security, e depois do filtro
        // que define a codificação (UTF-8) dos campos.
        registro.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1);
        return registro;
    }
}
