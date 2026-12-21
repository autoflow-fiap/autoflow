package com.autoflow.application.gateway;

import java.util.Optional;

public interface AberturaOsIdempotenciaGateway {

    record RegistroAbertura(String hashConteudo, Long ordemServicoId) {
    }

    Optional<RegistroAbertura> buscarChave(String chave);

    void registrar(String chave, String hashConteudo, Long ordemServicoId);
}
