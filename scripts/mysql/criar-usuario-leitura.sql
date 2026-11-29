-- Cria o usuário somente leitura do Power BI (ADR-007), com SELECT apenas nas visões.
--
-- Quem executa: o Marco, conectado como `root` (pelo MySQL Workbench, em 127.0.0.1:3307).
-- Quando: depois que o core subiu ao menos uma vez, porque as visões são criadas pelas
-- migrações Flyway; o GRANT numa visão que ainda não existe falha. Veja docs/powerbi.md.
--
-- A senha não fica neste arquivo: o MySQL a sorteia (IDENTIFIED BY RANDOM PASSWORD) e a
-- mostra uma única vez, no resultado do CREATE USER. Guarde-a só nas credenciais do Power BI.
--
-- Pode ser executado de novo sem efeito colateral: se o usuário já existir, o CREATE USER é
-- ignorado (com um aviso) e os GRANTs, que já foram dados, não mudam nada. Para trocar a
-- senha, use o ALTER USER descrito em docs/powerbi.md.
--
-- O banco é o do MYSQL_DATABASE do .env.example (`financeiro`). Se o seu .env usa outro nome,
-- troque `financeiro` nas linhas de GRANT antes de executar.

-- Host '%': as conexões vindas do Windows chegam ao container pela rede do Docker, com o IP
-- do gateway dessa rede (e não como 'localhost'). Quem impede o acesso de fora do notebook é
-- a porta, publicada só em 127.0.0.1:3307 (ADR-003).
CREATE USER IF NOT EXISTS 'powerbi_leitura'@'%'
    IDENTIFIED BY RANDOM PASSWORD;

-- Menor privilégio: nada de SELECT no banco inteiro (`financeiro`.*), só nas quatro visões.
-- As tabelas continuam invisíveis para este usuário; as visões leem as tabelas com os
-- privilégios de quem as criou (SQL SECURITY DEFINER, o padrão do MySQL).
GRANT SELECT ON financeiro.visao_lancamento     TO 'powerbi_leitura'@'%';
GRANT SELECT ON financeiro.visao_resumo_mensal  TO 'powerbi_leitura'@'%';
GRANT SELECT ON financeiro.visao_planejado_real TO 'powerbi_leitura'@'%';
GRANT SELECT ON financeiro.visao_reserva_mensal TO 'powerbi_leitura'@'%';

-- Conferência: deve listar USAGE (só o direito de conectar) e os quatro SELECTs acima.
SHOW GRANTS FOR 'powerbi_leitura'@'%';
