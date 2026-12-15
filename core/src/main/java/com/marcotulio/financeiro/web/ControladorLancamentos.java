package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.cadastro.CategoriaCadastrada;
import com.marcotulio.financeiro.cadastro.DestinatarioCadastrado;
import com.marcotulio.financeiro.cadastro.ServicoCategorias;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cadastro.TipoCategoria;
import com.marcotulio.financeiro.cartao.CartaoCadastrado;
import com.marcotulio.financeiro.cartao.ServicoCartoes;
import com.marcotulio.financeiro.compartilhado.ValorEmReais;
import com.marcotulio.financeiro.lancamento.LancamentoRegistrado;
import com.marcotulio.financeiro.lancamento.OrigemLancamento;
import com.marcotulio.financeiro.lancamento.ServicoDividas;
import com.marcotulio.financeiro.lancamento.ServicoLancamentos;
import com.marcotulio.financeiro.lancamento.TipoLancamento;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Tela de lançamentos (RF01, RF12, RF13): a lista de um mês de referência, o formulário de
 * registro e o de edição. Não há exclusão no MVP 1.
 *
 * <p>O controlador não decide nada sobre o lançamento: entrega os dados aos serviços e, se eles
 * recusarem, mostra a mensagem deles no formulário, com o que foi digitado.
 *
 * <p>Depois de gravar, responde com um redirecionamento para a lista (o padrão
 * "Post/Redirect/Get"): assim, atualizar a página não envia o formulário de novo.
 */
@Controller
@RequestMapping("/lancamentos")
class ControladorLancamentos {

    private static final String LISTA = "lancamentos/lista";
    private static final String FORMULARIO = "lancamentos/formulario";

    private static final Locale PORTUGUES_DO_BRASIL = Locale.of("pt", "BR");
    private static final DateTimeFormatter MES_POR_EXTENSO =
            DateTimeFormatter.ofPattern("MMMM 'de' yyyy", PORTUGUES_DO_BRASIL);
    private static final DateTimeFormatter DIA_E_MES = DateTimeFormatter.ofPattern("dd/MM");

    private final ServicoLancamentos lancamentos;
    private final ServicoDividas dividas;
    private final ServicoCategorias categorias;
    private final ServicoDestinatarios destinatarios;
    private final ServicoCartoes cartoes;
    private final Clock relogio;

    ControladorLancamentos(
            ServicoLancamentos lancamentos,
            ServicoDividas dividas,
            ServicoCategorias categorias,
            ServicoDestinatarios destinatarios,
            ServicoCartoes cartoes,
            Clock relogio) {
        this.lancamentos = lancamentos;
        this.dividas = dividas;
        this.categorias = categorias;
        this.destinatarios = destinatarios;
        this.cartoes = cartoes;
        this.relogio = relogio;
    }

    /** A lista de um mês de referência; sem o parâmetro {@code mes}, a do mês corrente. */
    @GetMapping
    String lista(@RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth mes, Model modelo) {
        YearMonth mesDaLista = mes == null ? YearMonth.now(relogio) : mes;
        modelo.addAttribute("mesPorExtenso", mesDaLista.format(MES_POR_EXTENSO));
        modelo.addAttribute("mesAnterior", mesDaLista.minusMonths(1));
        modelo.addAttribute("mesSeguinte", mesDaLista.plusMonths(1));
        modelo.addAttribute("linhas", linhasDoMes(mesDaLista));
        return LISTA;
    }

    @GetMapping("/novo")
    String novo(Model modelo) {
        FormularioLancamento formulario = FormularioLancamento.novo(LocalDate.now(relogio));
        modelo.addAttribute("formulario", formulario);
        return mostrarFormulario(modelo, formulario, null);
    }

    /**
     * Registra um lançamento avulso ou, se as parcelas foram informadas, uma compra parcelada
     * (RF12). O {@link BindingResult} guarda os erros de conversão (uma data impossível, por
     * exemplo) e, depois, a recusa dos serviços.
     */
    @PostMapping
    String registrar(
            @ModelAttribute("formulario") FormularioLancamento formulario,
            BindingResult erros,
            Model modelo,
            RedirectAttributes redirecionamento) {
        if (!erros.hasErrors()) {
            try {
                YearMonth mes = formulario.ehParcelado()
                        ? dividas.registrar(formulario.paraDivida(), OrigemLancamento.WEB)
                                .parcelas().getFirst().mesReferencia()
                        : lancamentos.registrar(formulario.paraLancamento(), OrigemLancamento.WEB).mesReferencia();
                return voltarParaALista(mes, "Lançamento registrado.", redirecionamento);
            } catch (IllegalArgumentException recusa) {
                erros.reject("lancamento.recusado", recusa.getMessage());
            }
        }
        return mostrarFormulario(modelo, formulario, null);
    }

    @GetMapping("/{id}/editar")
    String editar(@PathVariable long id, Model modelo) {
        LancamentoRegistrado lancamento = lancamentos.buscarPorId(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        FormularioLancamento formulario = FormularioLancamento.paraEditar(lancamento);
        modelo.addAttribute("formulario", formulario);
        return mostrarFormulario(modelo, formulario, id);
    }

    @PostMapping("/{id}")
    String salvarEdicao(
            @PathVariable long id,
            @ModelAttribute("formulario") FormularioLancamento formulario,
            BindingResult erros,
            Model modelo,
            RedirectAttributes redirecionamento) {
        if (!erros.hasErrors()) {
            try {
                YearMonth mes = lancamentos.editar(id, formulario.paraLancamento()).mesReferencia();
                return voltarParaALista(mes, "Lançamento alterado.", redirecionamento);
            } catch (IllegalArgumentException recusa) {
                erros.reject("lancamento.recusado", recusa.getMessage());
            }
        }
        return mostrarFormulario(modelo, formulario, id);
    }

    /**
     * O nome da página não depende do que o usuário enviou: o mês vai como parâmetro do
     * redirecionamento, e o aviso como "flash attribute", que sobrevive a um único
     * redirecionamento.
     */
    private static String voltarParaALista(YearMonth mes, String aviso, RedirectAttributes redirecionamento) {
        redirecionamento.addAttribute("mes", mes.toString());
        redirecionamento.addFlashAttribute("aviso", aviso);
        return "redirect:/lancamentos";
    }

    /**
     * As opções dos campos de escolha: só as ativas (RF02), mais a que o lançamento já usa, para
     * que editar um lançamento antigo não obrigue a trocar uma categoria ou um cartão desativado.
     *
     * @param lancamentoId {@code null} no registro; o id do lançamento na edição
     */
    private String mostrarFormulario(Model modelo, FormularioLancamento formulario, Long lancamentoId) {
        List<CategoriaCadastrada> opcoesDeCategoria = categorias.listarTodas().stream()
                .filter(categoria -> categoria.ativa() || Objects.equals(categoria.id(), formulario.getCategoriaId()))
                .toList();
        modelo.addAttribute("categoriasDeDespesa", opcoesDeCategoria.stream()
                .filter(categoria -> categoria.tipo() == TipoCategoria.DESPESA).toList());
        modelo.addAttribute("categoriasDeReceita", opcoesDeCategoria.stream()
                .filter(categoria -> categoria.tipo() == TipoCategoria.RECEITA).toList());
        modelo.addAttribute("destinatarios", destinatarios.listarTodos().stream()
                .filter(destinatario -> destinatario.ativo()
                        || Objects.equals(destinatario.id(), formulario.getDestinatarioId()))
                .toList());
        modelo.addAttribute("cartoes", cartoes.listarTodos().stream()
                .filter(cartao -> cartao.ativo() || Objects.equals(cartao.id(), formulario.getCartaoId()))
                .toList());
        modelo.addAttribute("lancamentoId", lancamentoId);
        return FORMULARIO;
    }

    /** Os lançamentos do mês, com os nomes de categoria, destinatário e cartão no lugar dos ids. */
    private List<LinhaDaLista> linhasDoMes(YearMonth mes) {
        Map<Long, String> nomesDasCategorias = categorias.listarTodas().stream()
                .collect(Collectors.toMap(CategoriaCadastrada::id, CategoriaCadastrada::nome));
        Map<Long, String> nomesDosDestinatarios = destinatarios.listarTodos().stream()
                .collect(Collectors.toMap(DestinatarioCadastrado::id, DestinatarioCadastrado::nome));
        Map<Long, String> nomesDosCartoes = cartoes.listarTodos().stream()
                .collect(Collectors.toMap(CartaoCadastrado::id, CartaoCadastrado::nome));
        return lancamentos.listarDoMes(mes).stream()
                .map(lancamento -> new LinhaDaLista(
                        lancamento.id(),
                        lancamento.dataCompra().format(DIA_E_MES),
                        lancamento.descricao(),
                        nomesDasCategorias.get(lancamento.categoriaId()),
                        nomesDosDestinatarios.get(lancamento.destinatarioId()),
                        lancamento.cartaoId() == null ? null : nomesDosCartoes.get(lancamento.cartaoId()),
                        ValorEmReais.formatar(lancamento.valor()),
                        lancamento.tipo() == TipoLancamento.RECEITA,
                        lancamento.dividaId() == null))
                .toList();
    }
}
