CREATE TABLE saga_checkpoint (
    id BIGSERIAL PRIMARY KEY,
    saga_id UUID NOT NULL UNIQUE,
    ordem_servico_id BIGINT NOT NULL,
    saga_type VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    step VARCHAR(100) NOT NULL,
    gate_epoch INTEGER,
    fence_id UUID,
    closure_id UUID,
    payload_json TEXT,
    aggregate_version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_saga_checkpoint_order ON saga_checkpoint(ordem_servico_id);
CREATE INDEX idx_saga_checkpoint_type_status ON saga_checkpoint(saga_type, status);

CREATE TABLE integration_outbox (
    id BIGSERIAL PRIMARY KEY,
    message_id UUID NOT NULL UNIQUE,
    destination VARCHAR(100) NOT NULL,
    message_kind VARCHAR(20) NOT NULL,
    message_type VARCHAR(150) NOT NULL,
    correlation_id UUID,
    causation_id UUID,
    saga_id UUID,
    aggregate_type VARCHAR(50) NOT NULL,
    aggregate_id VARCHAR(100) NOT NULL,
    aggregate_version BIGINT NOT NULL,
    publication_sequence BIGINT NOT NULL,
    payload_json TEXT NOT NULL,
    sent_at TIMESTAMP,
    send_attempt_count INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMP NOT NULL,
    UNIQUE (aggregate_type, aggregate_id, publication_sequence)
);

CREATE INDEX idx_integration_outbox_PENDENTE ON integration_outbox(sent_at, created_at);

CREATE TABLE integration_inbox (
    id BIGSERIAL PRIMARY KEY,
    message_id UUID NOT NULL UNIQUE,
    message_type VARCHAR(150) NOT NULL,
    producer VARCHAR(50) NOT NULL,
    correlation_id UUID,
    saga_id UUID,
    payload_hash VARCHAR(64) NOT NULL,
    processed_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL
);
