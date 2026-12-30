package com.marcotulio.financeiro.web;

import java.io.Serializable;
import java.util.List;
import java.util.UUID;

/**
 * As planilhas lidas no envio, guardadas na sessão do usuário até a importação ser gravada ou
 * substituída por outro envio. Guarda só os dados lidos, nunca o arquivo.
 *
 * @param id identifica o envio. As escolhas da prévia são casadas com as linhas pela posição
 *     ("paraQuemDaLinha-57"); se outro envio substituir este (em outra aba do navegador, por
 *     exemplo), as escolhas de uma página antiga cairiam em linhas erradas. A página leva o id, e
 *     escolhas com outro id são recusadas.
 */
record PlanilhasEnviadas(String id, List<PlanilhaLida> planilhas) implements Serializable {

    PlanilhasEnviadas {
        planilhas = List.copyOf(planilhas);
    }

    /** Um envio novo, com um id aleatório e imprevisível ({@link UUID#randomUUID()}). */
    static PlanilhasEnviadas novo(List<PlanilhaLida> planilhas) {
        return new PlanilhasEnviadas(UUID.randomUUID().toString(), planilhas);
    }

    boolean ehOEnvio(String outroId) {
        return id.equals(outroId);
    }
}
