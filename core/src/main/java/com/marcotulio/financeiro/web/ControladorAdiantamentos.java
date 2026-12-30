package com.marcotulio.financeiro.web;

import com.marcotulio.financeiro.cadastro.DestinatarioCadastrado;
import com.marcotulio.financeiro.cadastro.ServicoDestinatarios;
import com.marcotulio.financeiro.cartao.ServicoCartoes;
import com.marcotulio.financeiro.lancamento.AdiantamentoRegistrado;
import com.marcotulio.financeiro.lancamento.ServicoAdiantamentos;
import com.marcotulio.financeiro.lancamento.ServicoDividas;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Tela de adiantamento de dívida (RF12): escolher a dívida ativa e informar o valor pago, o valor
 * abatido e, se houver, o cartão. A quitação antecipada é o adiantamento que abate todo o saldo.
 *
 * <p>Como no {@link ControladorLancamentos}, o controlador não decide nada: entrega os dados ao
 * serviço e, se ele recusar, mostra a mensagem dele no formulário, com o que foi digitado. Depois
 * de gravar, redireciona para os lançamentos do mês do pagamento (Post/Redirect/Get).
 */
@Controller
@RequestMapping("/adiantamentos")
class ControladorAdiantamentos {

    private static final String FORMULARIO = "adiantamentos/formulario";

    private final ServicoAdiantamentos adiantamentos;
    private final ServicoDividas dividas;
    private final ServicoDestinatarios destinatarios;
    private final ServicoCartoes cartoes;
    private final Clock relogio;

    ControladorAdiantamentos(
            ServicoAdiantamentos adiantamentos,
            ServicoDividas dividas,
            ServicoDestinatarios destinatarios,
            ServicoCartoes cartoes,
            Clock relogio) {
        this.adiantamentos = adiantamentos;
        this.dividas = dividas;
        this.destinatarios = destinatarios;
        this.cartoes = cartoes;
        this.relogio = relogio;
    }

    @GetMapping("/novo")
    String novo(Model modelo) {
        modelo.addAttribute("formulario", FormularioAdiantamento.novo(LocalDate.now(relogio)));
        return mostrarFormulario(modelo, null);
    }

    @PostMapping
    String registrar(
            @ModelAttribute("formulario") FormularioAdiantamento formulario,
            BindingResult erros,
            Model modelo,
            RedirectAttributes redirecionamento) {
        if (!erros.hasErrors()) {
            try {
                AdiantamentoRegistrado registrado = adiantamentos.registrar(formulario.paraAdiantamento());
                redirecionamento.addAttribute("mes", registrado.pagamento().mesReferencia().toString());
                redirecionamento.addFlashAttribute("aviso", aviso(registrado));
                return "redirect:/lancamentos";
            } catch (IllegalArgumentException recusa) {
                erros.reject("adiantamento.recusado", recusa.getMessage());
            }
        }
        return mostrarFormulario(modelo, formulario.getCartaoId());
    }

    private static String aviso(AdiantamentoRegistrado registrado) {
        return registrado.dividaQuitada() ? "Adiantamento registrado: dívida quitada." : "Adiantamento registrado.";
    }

    /**
     * As dívidas ativas, com o "para quem" para distinguir dívidas de mesmo nome, e os cartões
     * ativos (mais o já escolhido, se tiver sido desativado).
     */
    private String mostrarFormulario(Model modelo, Long cartaoEscolhido) {
        Map<Long, String> nomesDosDestinatarios = destinatarios.listarTodos().stream()
                .collect(Collectors.toMap(DestinatarioCadastrado::id, DestinatarioCadastrado::nome));
        List<OpcaoDeDivida> opcoes = dividas.listarAtivas().stream()
                .map(divida -> new OpcaoDeDivida(divida.id(),
                        divida.descricao() + " · " + nomesDosDestinatarios.get(divida.destinatarioId())))
                .toList();
        modelo.addAttribute("dividas", opcoes);
        modelo.addAttribute("cartoes", cartoes.listarTodos().stream()
                .filter(cartao -> cartao.ativo() || Objects.equals(cartao.id(), cartaoEscolhido))
                .toList());
        return FORMULARIO;
    }
}
