# Relatórios no Power BI Desktop

Os relatórios do RF09 são feitos no **Power BI Desktop**, no notebook, lendo as visões SQL
que o `core` cria por migrações Flyway (ADR-007). As regras de cálculo (economia, reserva,
vigência do orçamento) ficam nas visões, testadas no repositório; o Power BI só agrega e
desenha.

## Regras

- **Só o Power BI Desktop.** O relatório **nunca** é publicado no serviço online do Power BI
  (botão "Publicar", app.powerbi.com): os dados financeiros sairiam do notebook (ADR-003).
- **Só o usuário `powerbi_leitura`.** Ele tem `SELECT` apenas nas quatro visões. Nunca use o
  `root` nem o usuário da aplicação (`MYSQL_USER`) no Power BI.
- **O `.pbix` não vai para o Git.** Ele guarda uma cópia dos dados importados; o
  `.gitignore` já o ignora.

## 1. Driver necessário

O conector "Banco de dados MySQL" do Power BI Desktop depende do **MySQL Connector/NET**, da
Oracle, que não vem instalado:

1. Baixe o instalador do Connector/NET em <https://dev.mysql.com/downloads/connector/net/>
   (versão 8 ou mais nova, que fala o método de autenticação padrão do MySQL 8.4,
   `caching_sha2_password`).
2. Instale e **reinicie o Power BI Desktop**.

Sem o driver, o Power BI mostra uma mensagem pedindo para instalá-lo ao tentar conectar.

## 2. Criar o usuário de leitura (uma vez)

Pré-requisito: o MySQL rodando (`docker compose up -d`) e o `core` iniciado ao menos uma vez,
para o Flyway ter criado as visões.

1. No MySQL Workbench, conecte em `127.0.0.1:3307` com o usuário `root` (senha
   `MYSQL_ROOT_PASSWORD` do `.env`).
2. Abra `scripts/mysql/criar-usuario-leitura.sql`. Se o `MYSQL_DATABASE` do seu `.env` não
   for `financeiro`, troque o nome do banco nas linhas de `GRANT`.
3. Execute o script inteiro (raio do Workbench).
4. No resultado do `CREATE USER`, copie a coluna **`generated password`**. O MySQL mostra a
   senha **uma única vez**; ela não fica em arquivo nenhum. Você vai colá-la no Power BI no
   passo 3.
5. No resultado do `SHOW GRANTS`, confira que aparecem só o `USAGE` e os quatro
   `GRANT SELECT` nas visões.

**Esqueceu a senha ou quer trocá-la?** Como `root`, execute:

```sql
ALTER USER 'powerbi_leitura'@'%' IDENTIFIED BY RANDOM PASSWORD;
```

e atualize a credencial no Power BI ("Arquivo → Opções e configurações → Configurações da
fonte de dados → Editar permissões").

## 3. Conectar o Power BI

1. "Obter dados" → **Banco de dados MySQL**.
2. Servidor: `127.0.0.1:3307` · Banco de dados: `financeiro`.
3. Credenciais: aba **Banco de dados**, usuário `powerbi_leitura` e a senha gerada no passo 2.
   O Power BI guarda a credencial no seu perfil do Windows, não no `.pbix`.
4. No Navegador, aparecem só as quatro visões (é tudo o que o usuário enxerga). Marque as que
   o relatório usa e carregue no modo **Importar**.

O banco só responde com o Docker rodando, e só no próprio notebook: a porta é publicada
apenas em `127.0.0.1` (ADR-003). Para atualizar os dados, suba o `docker compose` e clique
em "Atualizar".

## 4. As visões

Convenções que valem para todas:

- Valores em reais, `DECIMAL(12,2)`.
- `mes_referencia` é uma data com **dia 1** (`2026-10-01` = outubro de 2026), o mês de
  referência do lançamento (para compras no cartão, o mês da fatura, RN03).
- Lançamentos **excluídos** (exclusão lógica, ADR-006) não aparecem em nenhuma visão.

Mudar uma coluna de uma visão exige ajustar o `.pbix`: as visões são um contrato entre o
`core` e o relatório.

### `visao_lancamento` — os lançamentos, com nomes legíveis

Uma linha por lançamento. Serve à visão por mês de referência e por data da compra e ao
filtro por "para quem" (RF09).

| Coluna | Significado |
|---|---|
| `id` | Identificador do lançamento |
| `tipo` | `RECEITA` ou `DESPESA` |
| `valor` | Valor, sempre positivo |
| `valor_com_sinal` | Positivo na receita, negativo na despesa: somar a coluna dá o resultado |
| `descricao` | Descrição do lançamento |
| `data_compra` | Data em que a compra (ou a receita) aconteceu |
| `mes_referencia` | Mês de referência (dia 1) |
| `categoria_id`, `categoria` | Categoria (id e nome) |
| `categoria_ativa` | Se a categoria ainda está ativa (lançamentos antigos podem ter categoria inativa) |
| `destinatario_id`, `para_quem` | Para quem é o lançamento (id e nome) |
| `cartao_id`, `cartao`, `cartao_nome` | Cartão (id, apelido e nome); nulos se não foi no cartão |
| `origem` | De onde veio o lançamento: `WEB`, `BOT` ou `IMPORTACAO` (planilha antiga) |

### `visao_resumo_mensal` — o resumo de cada mês

Uma linha por mês de referência com lançamentos (inclusive meses futuros, por causa das
parcelas). Corresponde ao resumo mensal da planilha (RF09), sem os saldos, que estão em
`visao_reserva_mensal`.

| Coluna | Significado |
|---|---|
| `mes_referencia` | Mês de referência (dia 1) |
| `receitas` | Soma das receitas do mês |
| `despesas` | Soma das despesas do mês |
| `resultado` | `receitas − despesas` |
| `compras_ativos` | Despesas da categoria Investimentos (compra de ativos, RF17) |
| `vendas_ativos` | Receitas da categoria Investimentos (venda de ativos, RF17) |
| `percentual_economia` | Economia do mês pela fórmula do RF04: `(resultado + compras_ativos − vendas_ativos) ÷ receitas × 100`, com duas casas. Nulo se o mês não tem receita |
| `meta_economia` | Meta de economia vigente no mês (a mais recente com início até o mês); nula antes da primeira meta |

### `visao_planejado_real` — planejado × real por categoria

Uma linha por mês e categoria (RF04, RF09). Aparecem as categorias com orçamento vigente no
mês (mesmo sem lançamento) e as com lançamento no mês (mesmo sem orçamento).

| Coluna | Significado |
|---|---|
| `mes_referencia` | Mês de referência (dia 1) |
| `categoria_id`, `categoria` | Categoria (id e nome) |
| `tipo` | Tipo da categoria: `RECEITA` ou `DESPESA` |
| `valor_planejado` | Orçamento vigente no mês (o mais recente com início até o mês); zero se não há |
| `valor_real` | Soma dos lançamentos da categoria no mês; zero se não há |
| `diferenca` | `valor_planejado − valor_real`. Na despesa, negativo = gastou acima do planejado; na receita, negativo = recebeu acima do planejado |

Mudar o orçamento não altera os meses anteriores: cada mês usa o orçamento vigente nele.

### `visao_reserva_mensal` — a reserva acumulada

Uma linha por mês com lançamentos ou ajustes de reserva, **até o mês em andamento** (fuso de
São Paulo). Dá o saldo inicial e o final do resumo mensal (RF09) e a evolução da reserva
(RF18). A reserva é sempre calculada, nunca gravada, e pode ser negativa.

| Coluna | Significado |
|---|---|
| `mes_referencia` | Mês (dia 1) |
| `ajustes_mes` | Soma dos ajustes de reserva com data no mês (por exemplo, o saldo inicial da importação) |
| `resultado_mes` | Receitas − despesas do mês |
| `reserva_inicio_mes` | Reserva no fim do mês anterior: o **saldo inicial** do mês |
| `reserva_fim_mes` | `reserva_inicio_mes + ajustes_mes + resultado_mes`: o **saldo final** do mês |

Meses sem nenhum lançamento nem ajuste não geram linha; a reserva deles é a do último mês
listado. Meses futuros (parcelas já lançadas) só entram quando chegarem.
