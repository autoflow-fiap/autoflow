package com.autoflow.application.gateway;

import java.util.Optional;

/** Identidade de idempotência da abertura de OS (Idempotency-Key). */
public interface AberturaOsIdempotenciaGateway {

    record RegistroAbertura(String hashConteudo, Long ordemServicoId) {
    }

    /** Busca o registro da chave, serializando aberturas concorrentes com a mesma chave. */
    Optional<RegistroAbertura> buscarBloqueando(String chave);

    void registrar(String chave, String hashConteudo, Long ordemServicoId);
}
