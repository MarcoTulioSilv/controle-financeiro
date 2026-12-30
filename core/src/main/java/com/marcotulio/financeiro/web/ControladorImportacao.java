package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.cadastro.CategoriaCadastrada;
import com.marcotulio.financeiro.cadastro.DestinatarioCadastrado;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import com.marcotulio.financeiro.lancamento.ServicoLancamentos;
import com.marcotulio.financeiro.planejamento.ServicoPlanejamento;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Importação do histórico da planilha (RF11), em três passos: envio dos arquivos, prévia com as
 * escolhas do usuário e gravação.
 *
 * <p>Os arquivos são lidos em memória no envio e descartados logo depois; só os dados lidos
 * ficam na sessão do usuário, até a gravação. Nada é gravado no banco antes da confirmação.
 */
@Controller
@RequestMapping("/importacao")
class ControladorImportacao {

    /** O nome do atributo da sessão com as {@link PlanilhasEnviadas}. */
    static final String PLANILHAS_NA_SESSAO = "importacao.planilhas";

    private static final String ENVIO = "importacao/envio";
    private static final String PREVIA = "importacao/previa";
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /**
     * Quatro anos de planilhas. O Tomcat aceita 50 partes por envio ({@code max-part-count}): os
     * arquivos e o token CSRF. Com 48, sobra folga, e quem passa disso vê a mesma mensagem que
     * aparece quando o próprio Tomcat recusa o envio ({@link FiltroDoEnvioDeArquivos}).
     */
    static final int MAXIMO_DE_ARQUIVOS = 48;

    /** Os números repetem os limites do application.yaml. */
    static final String MENSAGEM_DO_LIMITE = "O envio passou do limite: no máximo " + MAXIMO_DE_ARQUIVOS
            + " arquivos de uma vez, cada um com até 5MB, e 40MB ao todo. Envie os meses em partes, do mais"
            + " antigo para o mais recente.";

    private final ServicoCategorias categorias;
    private final ServicoDestinatarios destinatarios;
    private final ServicoLancamentos lancamentos;
    private final ServicoPlanejamento planejamento;
    private final GravacaoDaImportacao gravacao;
    private final Clock relogio;

    ControladorImportacao(
            ServicoCategorias categorias,
            ServicoDestinatarios destinatarios,
            ServicoLancamentos lancamentos,
            ServicoPlanejamento planejamento,
            GravacaoDaImportacao gravacao,
            Clock relogio) {
        this.categorias = categorias;
        this.destinatarios = destinatarios;
        this.lancamentos = lancamentos;
        this.planejamento = planejamento;
        this.gravacao = gravacao;
        this.relogio = relogio;
    }

    /** Para a página de envio informar o limite. */
    @ModelAttribute("maximoDeArquivos")
    int maximoDeArquivos() {
        return MAXIMO_DE_ARQUIVOS;
    }

    /** @param limite presente quando o {@link FiltroDoEnvioDeArquivos} recusou um envio fora dos limites */
    @GetMapping
    String envio(@RequestParam(required = false) String limite, Model modelo) {
        if (limite != null) {
            modelo.addAttribute("erro", MENSAGEM_DO_LIMITE);
        }
        return ENVIO;
    }

    /**
     * Lê os arquivos enviados, um por mês (ERS, Apêndice C.1). Um arquivo fora do modelo recusa o
     * envio inteiro, com a mensagem do leitor.
     */
    @PostMapping
    String receber(@RequestParam("arquivos") List<MultipartFile> arquivos, HttpSession sessao, Model modelo) {
        // Sem arquivo escolhido, o navegador ainda manda uma parte, vazia e sem nome.
        List<MultipartFile> escolhidos = arquivos.stream().filter(arquivo -> !arquivo.isEmpty()).toList();
        if (escolhidos.isEmpty()) {
            modelo.addAttribute("erro", "Escolha ao menos um arquivo .xlsx.");
            return ENVIO;
        }
        if (escolhidos.size() > MAXIMO_DE_ARQUIVOS) {
            modelo.addAttribute("erro", MENSAGEM_DO_LIMITE);
            return ENVIO;
        }
        List<PlanilhaLida> planilhas = new ArrayList<>();
        for (MultipartFile arquivo : escolhidos) {
            String nome = nomeDoArquivo(arquivo);
            try (InputStream conteudo = arquivo.getInputStream()) {
                planilhas.add(LeitorDaPlanilha.ler(nome, conteudo));
            } catch (IllegalArgumentException foraDoModelo) {
                modelo.addAttribute("erro", foraDoModelo.getMessage());
                return ENVIO;
            } catch (IOException falhaNoEnvio) {
                modelo.addAttribute("erro", "Não foi possível ler o arquivo " + nome + ".");
                return ENVIO;
            }
        }
        sessao.setAttribute(PLANILHAS_NA_SESSAO, PlanilhasEnviadas.novo(planilhas));
        return "redirect:/importacao/previa";
    }

    /** A primeira prévia, com as escolhas sugeridas. */
    @GetMapping("/previa")
    String previa(HttpSession sessao, Model modelo) {
        PlanilhasEnviadas enviadas = planilhasEnviadas(sessao);
        if (enviadas == null) {
            return "redirect:/importacao";
        }
        List<CategoriaCadastrada> todasAsCategorias = categorias.listarTodas();
        List<DestinatarioCadastrado> todosOsDestinatarios = destinatarios.listarTodos();
        EscolhasDaImportacao sugeridas = PreviaDaImportacao.sugerir(
                enviadas.planilhas(), todasAsCategorias, todosOsDestinatarios, YearMonth.now(relogio));
        return mostrarPrevia(modelo, enviadas, PreviaDaImportacao.montar(
                enviadas.planilhas(), sugeridas, todasAsCategorias, todosOsDestinatarios, importacoesAnteriores()));
    }

    /**
     * Monta a prévia com as escolhas do formulário e, se o botão foi o de importar e não há
     * pendências, grava. Os campos chegam num mapa porque os nomes dependem das planilhas
     * ({@code categoria-0}, {@code paraQuemDaLinha-57}...); quem os lê é a {@link EscolhasDaImportacao}.
     */
    @PostMapping("/previa")
    String atualizarOuImportar(
            @RequestParam Map<String, String> campos,
            @RequestParam(defaultValue = "atualizar") String acao,
            HttpSession sessao,
            Model modelo,
            RedirectAttributes redirecionamento) {
        PlanilhasEnviadas enviadas = planilhasEnviadas(sessao);
        if (enviadas == null) {
            redirecionamento.addFlashAttribute("erro", "A prévia expirou: envie os arquivos de novo.");
            return "redirect:/importacao";
        }
        if (!enviadas.ehOEnvio(campos.get("envio"))) {
            redirecionamento.addFlashAttribute("erro", "Outros arquivos foram enviados depois desta prévia (talvez em"
                    + " outra aba). Esta é a prévia do envio mais recente: confira as escolhas antes de importar.");
            return "redirect:/importacao/previa";
        }
        PreviaDaImportacao previa = PreviaDaImportacao.montar(enviadas.planilhas(),
                EscolhasDaImportacao.dosCampos(campos), categorias.listarTodas(), destinatarios.listarTodos(),
                importacoesAnteriores());
        if ("importar".equals(acao) && previa.podeImportar()) {
            try {
                int importados = gravacao.gravar(previa);
                sessao.removeAttribute(PLANILHAS_NA_SESSAO);
                redirecionamento.addAttribute("mes", mesMaisAntigo(previa).toString());
                redirecionamento.addFlashAttribute("aviso", "Importação concluída: " + importados + " lançamentos.");
                return "redirect:/lancamentos";
            } catch (IllegalArgumentException recusa) {
                modelo.addAttribute("erro", recusa.getMessage());
            }
        }
        return mostrarPrevia(modelo, enviadas, previa);
    }

    private String mostrarPrevia(Model modelo, PlanilhasEnviadas enviadas, PreviaDaImportacao previa) {
        List<CategoriaCadastrada> todas = categorias.listarTodas();
        modelo.addAttribute("envio", enviadas.id());
        modelo.addAttribute("previa", previa);
        modelo.addAttribute("categoriasDeDespesa", todas.stream()
                .filter(categoria -> categoria.tipo() == TipoCategoria.DESPESA).toList());
        modelo.addAttribute("categoriasDeReceita", todas.stream()
                .filter(categoria -> categoria.tipo() == TipoCategoria.RECEITA).toList());
        modelo.addAttribute("destinatarios", destinatarios.listarTodos());
        PreviaDaImportacao.AjusteInicial ajuste = previa.ajusteInicial();
        if (ajuste != null) {
            modelo.addAttribute("saldoInicial", ValorEmReais.formatar(ajuste.valor()));
            modelo.addAttribute("dataDoAjuste", ajuste.data().format(DATA));
        }
        return PREVIA;
    }

    /** O que já foi importado antes, para a prévia não duplicar meses nem o saldo inicial. */
    private PreviaDaImportacao.ImportacoesAnteriores importacoesAnteriores() {
        return new PreviaDaImportacao.ImportacoesAnteriores(lancamentos.mesesComLancamentosImportados(),
                planejamento.existeAjusteDeReservaComMotivoIniciadoPor(PreviaDaImportacao.MOTIVO_DO_SALDO_INICIAL));
    }

    /** O mês da lista de lançamentos aberta depois da importação. */
    private static YearMonth mesMaisAntigo(PreviaDaImportacao previa) {
        return previa.arquivos().stream()
                .map(PreviaDaImportacao.Arquivo::mes)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElseThrow();
    }

    private static PlanilhasEnviadas planilhasEnviadas(HttpSession sessao) {
        return sessao.getAttribute(PLANILHAS_NA_SESSAO) instanceof PlanilhasEnviadas enviadas ? enviadas : null;
    }

    /**
     * Só o nome, sem pastas: alguns navegadores mandam o caminho inteiro do arquivo no computador
     * do usuário. O nome só aparece nas mensagens e na prévia.
     */
    private static String nomeDoArquivo(MultipartFile arquivo) {
        String original = arquivo.getOriginalFilename();
        if (original == null || original.isBlank()) {
            return "sem nome";
        }
        return original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1);
    }
}
