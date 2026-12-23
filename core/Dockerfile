# Imagem do core em dois estágios (multi-stage build):
#   1. "compilacao": tem o JDK e o Maven; compila e empacota o .jar;
#   2. final: só o JRE e o .jar. O JDK, o Maven, o código-fonte e o cache de dependências
#      ficam para trás, o que deixa a imagem menor e com menos coisa para atacar.
#
# As imagens base são fixadas pela etiqueta (versão exata do Java) e pelo digest (sha256), que
# identifica o conteúdo: mesmo que alguém republique a etiqueta, o build usa a mesma imagem.
# O Dependabot (ecossistema docker) propõe as atualizações de etiqueta e digest juntas.

# ---------- Estágio 1: compilação ----------
FROM eclipse-temurin:25.0.5.1_2-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f AS compilacao

WORKDIR /fonte

# Primeiro só o que define as dependências: enquanto o pom.xml não muda, o Docker reaproveita
# esta camada (cache) e não baixa tudo de novo a cada alteração no código.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw --batch-mode dependency:go-offline

COPY spotbugs-exclusoes.xml ./
COPY src/ src/

# Os testes não rodam aqui: os de integração precisam do Docker (Testcontainers) e já rodam
# no pipeline, com o "verify" completo, antes de qualquer merge.
RUN ./mvnw --batch-mode package -DskipTests

# ---------- Estágio 2: imagem final ----------
FROM eclipse-temurin:25.0.5.1_2-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd

# Correções que o Ubuntu já publicou e a imagem base acima ainda não traz:
# - glibc (libc6, libc-bin, locales): CVE-2026-136270, corrigida em 2.39-0ubuntu8.13;
# - shadow-utils (login, passwd): CVE-2026-150246, corrigida em 1:4.13+dfsg1-4ubuntu3.4.
# Só esses pacotes são atualizados, sem versão fixa porque o repositório do Ubuntu mantém apenas a
# mais recente. Remover cada um quando o Dependabot trouxer um digest da imagem base que já o
# corrija (confira com o Trivy).
RUN apt-get update \
    && apt-get install --yes --no-install-recommends --only-upgrade libc6 libc-bin locales login passwd \
    && rm -rf /var/lib/apt/lists/*

# Usuário sem privilégios: se alguém explorar uma falha da aplicação, não vira root no container.
RUN groupadd --system financeiro \
    && useradd --system --gid financeiro --no-create-home --shell /usr/sbin/nologin financeiro

# A aplicação procura os dados iniciais em "../config/dados-iniciais.yml" (application.yaml).
# Rodando em /app/core, o caminho vira /app/config/dados-iniciais.yml, onde o docker-compose.yml
# monta a pasta config/ do notebook, somente leitura. O arquivo nunca entra na imagem.
WORKDIR /app/core

# O spring-boot-maven-plugin guarda o .jar original como *.jar.original; o *.jar pega só o
# executável.
COPY --from=compilacao /fonte/target/*.jar app.jar

USER financeiro

EXPOSE 8443

ENTRYPOINT ["java", "-jar", "app.jar"]
