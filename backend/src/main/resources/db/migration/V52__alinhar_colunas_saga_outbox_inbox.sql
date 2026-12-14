-- Alinha as colunas criadas na V51 aos nomes mapeados pelas entidades JPA de Atendimento.
ALTER TABLE saga_checkpoint RENAME COLUMN saga_type TO tipo_saga;
ALTER TABLE saga_checkpoint RENAME COLUMN gate_epoch TO epoca_gate;
ALTER TABLE saga_checkpoint RENAME COLUMN fence_id TO id_cerca;
ALTER TABLE saga_checkpoint RENAME COLUMN closure_id TO id_fechamento;
ALTER TABLE saga_checkpoint RENAME COLUMN payload_json TO conteudo_json;
ALTER TABLE saga_checkpoint RENAME COLUMN aggregate_version TO versao_agregado;
ALTER TABLE saga_checkpoint RENAME COLUMN created_at TO criado_em;
ALTER TABLE saga_checkpoint RENAME COLUMN updated_at TO atualizado_em;

ALTER TABLE integration_outbox RENAME COLUMN message_id TO mensagem_id;
ALTER TABLE integration_outbox RENAME COLUMN destination TO destino_fila;
ALTER TABLE integration_outbox RENAME COLUMN message_kind TO natureza_mensagem;
ALTER TABLE integration_outbox RENAME COLUMN message_type TO tipo_mensagem;
ALTER TABLE integration_outbox RENAME COLUMN causation_id TO id_causadora;
ALTER TABLE integration_outbox RENAME COLUMN aggregate_type TO tipo_agregado;
ALTER TABLE integration_outbox RENAME COLUMN aggregate_id TO id_agregado;
ALTER TABLE integration_outbox RENAME COLUMN aggregate_version TO versao_agregado;
ALTER TABLE integration_outbox RENAME COLUMN publication_sequence TO sequencia_publicacao;
ALTER TABLE integration_outbox RENAME COLUMN sent_at TO enviado_em;
ALTER TABLE integration_outbox RENAME COLUMN send_attempt_count TO quantidade_tentativas_envio;
ALTER TABLE integration_outbox RENAME COLUMN last_error TO ultimo_erro;
ALTER TABLE integration_outbox RENAME COLUMN created_at TO criado_em;

ALTER TABLE integration_inbox RENAME COLUMN message_id TO mensagem_id;
ALTER TABLE integration_inbox RENAME COLUMN message_type TO tipo_mensagem;
ALTER TABLE integration_inbox RENAME COLUMN producer TO servico_origem;
ALTER TABLE integration_inbox RENAME COLUMN payload_hash TO hash_conteudo;
ALTER TABLE integration_inbox RENAME COLUMN processed_at TO processado_em;
ALTER TABLE integration_inbox RENAME COLUMN created_at TO criado_em;

DROP INDEX idx_saga_checkpoint_order;
DROP INDEX idx_saga_checkpoint_type_status;
DROP INDEX idx_integration_outbox_pending;
CREATE INDEX idx_checkpoint_os ON saga_checkpoint(ordem_servico_id);
CREATE INDEX idx_checkpoint_tipo_status ON saga_checkpoint(tipo_saga, status);
