CREATE TABLE integration_order_identity (
    ordem_servico_id BIGINT PRIMARY KEY REFERENCES ordem_servico(id),
    os_id UUID NOT NULL UNIQUE,
    filial_id UUID NOT NULL,
    criado_em TIMESTAMP NOT NULL
);
