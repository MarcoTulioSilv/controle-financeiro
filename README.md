# Controle Financeiro Doméstico

Sistema pessoal de controle financeiro para um domicílio: lançamentos por WhatsApp, cartões de
crédito com cálculo de fatura, orçamento, reserva e patrimônio. Roda localmente, **sem nenhuma
porta exposta à internet**.

Projeto de estudo construído com o **SWEBOK 4.0** como guia e práticas de **DevSecOps**.

> Os nomes de pessoas, bancos e fontes de renda nos documentos são fictícios.

## Stack

| Componente | Tecnologia |
|---|---|
| core | Java 25 (LTS) + Spring Boot, Spring Security, Spring Data JPA, Flyway, Hibernate Envers, Thymeleaf + HTMX |
| gateway | TypeScript + Node.js LTS + Baileys |
| Banco | MySQL 8 |
| Execução | Docker Compose |

## Documentação

| Documento | Conteúdo |
|---|---|
| [ERS](docs/ERS.md) | Especificação de requisitos |
| [ADRs](docs/adr/README.md) | Decisões de arquitetura |
| [Design](docs/design/) | Modelo de dados, máquinas de estado, contrato gateway → core, interpretador, módulos |

## Primeiros passos

1. Copie `.env.example` para `.env`.
2. Gere cada senha e o token com um gerador criptográfico (PowerShell):
   ```powershell
   $b = New-Object byte[] 32
   [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
   [Convert]::ToBase64String($b)
   ```
   Não use `Get-Random` para segredos: ele não é criptograficamente seguro.
3. Preencha o `.env`.

## Rodando localmente

### Variáveis que o `core` lê

Nenhuma credencial fica no repositório: a conexão com o banco vem de variáveis de ambiente,
as mesmas usadas pelo serviço `mysql` do Docker Compose.

| Variável | Para que serve | Padrão |
|---|---|---|
| `MYSQL_DATABASE` | nome do banco | obrigatória |
| `MYSQL_USER` | usuário da aplicação | obrigatória |
| `MYSQL_PASSWORD` | senha da aplicação | obrigatória |
| `MYSQL_HOST` | host do MySQL | `mysql` (nome do serviço no Compose); `127.0.0.1` no perfil `local` |
| `MYSQL_PORT` | porta do MySQL | `3306`; `3307` no perfil `local` |

### Passo a passo

1. Suba o banco (ele publica a porta apenas em `127.0.0.1:3307`):
   ```powershell
   docker compose up -d mysql
   ```
2. Carregue as variáveis do `.env` na sessão atual do PowerShell:
   ```powershell
   Get-Content .env | Where-Object { $_ -match '^\s*[^#\s]' } | ForEach-Object {
     $nome, $valor = $_ -split '=', 2
     [Environment]::SetEnvironmentVariable($nome.Trim(), $valor.Trim(), 'Process')
   }
   ```
3. Suba a aplicação com o perfil `local`, que aponta para `127.0.0.1:3307`:
   ```powershell
   cd core
   .\mvnw.cmd spring-boot:run -D"spring-boot.run.profiles=local"
   ```

### Banco de dados

Todo o schema vem das migrações do Flyway, em `core/src/main/resources/db/migration`
(o Hibernate roda com `ddl-auto=validate` e nunca cria nem altera tabelas). Ao subir, a
aplicação aplica as migrações que ainda faltam.

### Testes

```powershell
cd core
.\mvnw.cmd verify
```

Os testes de integração sobem um MySQL 8.4 em container com o Testcontainers, então o
**Docker Desktop precisa estar rodando**. Eles não usam o `.env` nem o banco do Compose: cada
execução começa com um banco limpo, o que também permite rodá-los no pipeline.

Além dos testes, o `verify` reprova o build se:
- a cobertura (JaCoCo) ficar abaixo de 90% de linhas ou de desvios nos pacotes `cartao` e
  `interpretador` e nas classes `Dinheiro*`/`Valor*`. Relatório em
  `core/target/site/jacoco/index.html`;
- o SpotBugs com FindSecBugs encontrar um alerta. Os alertas aparecem na saída do `verify`
  (linhas `[ERROR] Low/Medium/High: ...`). Alerta aceito vai para `core/spotbugs-exclusoes.xml`, sempre
  com a justificativa.

No pipeline, o Semgrep analisa o repositório inteiro (Java, TypeScript, workflows e Compose).

## Rodando tudo no Docker (acesso pelo celular, com HTTPS)

Com `docker compose up -d`, o banco e o `core` sobem juntos: o `core` espera o MySQL ficar
saudável, aplica as migrações e atende em **HTTPS**, na porta 8443, **só no IP do notebook na
rede de casa** (nunca em `0.0.0.0`, ADR-003). O roteador não redireciona porta nenhuma para o
notebook: de fora de casa o sistema é inalcançável.

### 1. Descubra e fixe o IP do notebook

```powershell
ipconfig   # anote o "Endereço IPv4" do adaptador Wi-Fi, ex.: 192.168.0.10
```

Reserve esse IP para o notebook no roteador (reserva DHCP). Se o IP mudar, o Compose publica
no IP antigo, que deixa de existir, e o certificado deixa de valer: será preciso trocar o
`.env` e gerar o certificado de novo.

Acrescente ao `.env` (o Compose para com erro se ela faltar, em vez de abrir a porta em todas
as interfaces):

| Variável | Para que serve | Exemplo |
|---|---|---|
| `CORE_IP_REDE_LOCAL` | IP do notebook na rede de casa, onde a interface web é publicada | `192.168.0.10` |

As demais configurações do `core` em container (HTTPS, porta, cookie só em HTTPS, host do
banco) ficam no próprio `docker-compose.yml`, porque não são segredos nem mudam de uma casa
para outra.

### 2. Gere o certificado com o mkcert

O HTTPS precisa de um certificado que o navegador confie. Um certificado "de verdade" exige
um domínio público; na rede de casa, o [mkcert](https://github.com/FiloSottile/mkcert) cria
uma **autoridade certificadora (CA) local**, instalada só nos seus aparelhos, e com ela assina
o certificado do notebook.

```powershell
winget install FiloSottile.mkcert   # ou: choco install mkcert
mkcert -install                      # cria a CA local e a instala no Windows
mkdir certificados
mkcert -cert-file certificados/core.pem -key-file certificados/core-chave.pem 192.168.0.10 localhost 127.0.0.1
```

Troque `192.168.0.10` pelo IP do passo 1. Os nomes `core.pem` e `core-chave.pem` são os que o
`docker-compose.yml` espera. A pasta `certificados/` está no `.gitignore` e entra no container
por volume, somente leitura: **nunca** vai para o Git nem para a imagem.

> **Cuidado:** a pasta mostrada por `mkcert -CAROOT` contém `rootCA-key.pem`, a chave da sua
> CA. Quem a tiver consegue criar certificados em que os seus aparelhos confiam para
> **qualquer** site. Ela nunca sai do notebook; nos celulares vai só o `rootCA.pem`.

### 3. Instale a CA nos celulares

Sem isto o celular mostra "conexão não é particular". Copie para o celular **apenas** o
arquivo `rootCA.pem` da pasta indicada por `mkcert -CAROOT` (por cabo USB, por exemplo).

- **Android:** Configurações → Segurança e privacidade → Mais configurações de segurança →
  Criptografia e credenciais → Instalar um certificado → **Certificado CA** → escolha o
  `rootCA.pem`. (Os nomes dos menus variam um pouco entre fabricantes; procure por
  "certificado CA" nas configurações.)
- **iPhone:** abra o `rootCA.pem` (por exemplo, enviando-o pelo AirDrop) e instale o perfil em
  Ajustes → Geral → VPN e Gerenciamento de Dispositivo. Depois **ative a confiança** em
  Ajustes → Geral → Sobre → Ajustes de Confiança de Certificados → ligue a chave do "mkcert".

### 4. Suba tudo

```powershell
docker compose up -d --build
docker compose logs -f core
```

Acesse `https://192.168.0.10:8443` (com o seu IP) no celular ou no notebook. Na primeira vez,
o Windows pode perguntar se o Docker pode receber conexões: permita **só em redes privadas**.

Os dados iniciais reais (`config/dados-iniciais.yml`) também entram por volume somente
leitura: a pasta `config/` do notebook aparece em `/app/config` no container. A imagem
nunca contém dados pessoais nem certificados.

Depois de mudar o código do `core`, rode de novo `docker compose up -d --build` para
reconstruir a imagem.

### No pipeline

O job "Imagem do core" constrói a imagem e a varre com o **Trivy**, que reprova o PR se
houver vulnerabilidade alta ou crítica com correção disponível. O Dependabot propõe as
atualizações das imagens base (`core/Dockerfile`) e das imagens do `docker-compose.yml`.
