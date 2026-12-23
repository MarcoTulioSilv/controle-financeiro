-- Adiantamento de dívida (RF12, ERS v1.4). Modelo de dados, bloco B, seção 3.9.
--
-- O usuário paga um valor (o "valor pago") e o credor abate outro, maior ou igual (o "valor
-- abatido"; a diferença é o desconto). A quitação antecipada é o adiantamento que abate todo o
-- saldo devedor (seção 3.8).
--
-- O valor pago NÃO é uma coluna: é o `valor` do lançamento do pagamento (`lancamento_id`).
-- Guardá-lo aqui também criaria duas fontes da mesma informação.
--
-- Regras que dependem de outras linhas (valor abatido ≤ saldo devedor; valor pago ≤ valor
-- abatido; pagamento na categoria Dívidas e com o "para quem" da dívida) ficam na aplicação.
CREATE TABLE adiantamento_divida (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    divida_id      BIGINT        NOT NULL,
    lancamento_id  BIGINT        NOT NULL,
    valor_abatido  DECIMAL(12,2) NOT NULL,
    status         VARCHAR(10)   NOT NULL,
    criado_em      DATETIME(3)   NOT NULL,
    criado_por     VARCHAR(50)   NOT NULL,
    atualizado_em  DATETIME(3)   NOT NULL,
    atualizado_por VARCHAR(50)   NOT NULL,
    versao         BIGINT        NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_adiantamento_divida_divida FOREIGN KEY (divida_id) REFERENCES divida (id),
    CONSTRAINT fk_adiantamento_divida_lancamento FOREIGN KEY (lancamento_id) REFERENCES lancamento (id),
    -- Um lançamento é o pagamento de no máximo um adiantamento.
    CONSTRAINT uk_adiantamento_divida_lancamento UNIQUE (lancamento_id),
    CONSTRAINT ck_adiantamento_divida_valor_abatido_positivo CHECK (valor_abatido > 0),
    CONSTRAINT ck_adiantamento_divida_status CHECK (status IN ('PENDENTE', 'APLICADO', 'DESCARTADO'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
