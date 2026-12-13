-- Backoff persistido e quarentena da Outbox.
ALTER TABLE integration_outbox ADD COLUMN proximo_envio_em TIMESTAMP;
ALTER TABLE integration_outbox ADD COLUMN quarentena_em TIMESTAMP;
CREATE INDEX idx_outbox_pendente ON integration_outbox(criado_em)
    WHERE enviado_em IS NULL AND quarentena_em IS NULL;

-- Fatos podem não pertencer a uma Saga.
ALTER TABLE integration_inbox ALTER COLUMN saga_id DROP NOT NULL;

-- Idempotência da abertura de OS (Idempotency-Key).
CREATE TABLE idempotencia_abertura_os (
    chave VARCHAR(100) PRIMARY KEY,
    hash_conteudo VARCHAR(64) NOT NULL,
    ordem_servico_id BIGINT NOT NULL REFERENCES ordem_servico(id),
    criado_em TIMESTAMP NOT NULL
);
