package com.marcotulio.financeiro.web;

import java.io.Serializable;
import java.util.List;

/**
 * As planilhas lidas no envio, guardadas na sessão do usuário até a importação ser gravada ou
 * substituída por outro envio. Guarda só os dados lidos, nunca o arquivo.
 */
record PlanilhasEnviadas(List<PlanilhaLida> planilhas) implements Serializable {

    PlanilhasEnviadas {
        planilhas = List.copyOf(planilhas);
    }
}
