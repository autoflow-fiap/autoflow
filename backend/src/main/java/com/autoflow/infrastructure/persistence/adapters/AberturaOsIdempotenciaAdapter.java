package com.autoflow.infrastructure.persistence.adapters;

import com.autoflow.application.gateway.AberturaOsIdempotenciaGateway;
import com.autoflow.infrastructure.persistence.entity.ordemservico.IdempotenciaAberturaOsEntity;
import com.autoflow.infrastructure.persistence.repository.IdempotenciaAberturaOsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class AberturaOsIdempotenciaAdapter implements AberturaOsIdempotenciaGateway {

    private final IdempotenciaAberturaOsRepository repository;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<RegistroAbertura> buscarBloqueando(String chave) {
        repository.bloquearChave(chave);
        return repository.findById(chave)
                .map(e -> new RegistroAbertura(e.getHashConteudo(), e.getOrdemServicoId()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(String chave, String hashConteudo, Long ordemServicoId) {
        IdempotenciaAberturaOsEntity entity = new IdempotenciaAberturaOsEntity();
        entity.setChave(chave);
        entity.setHashConteudo(hashConteudo);
        entity.setOrdemServicoId(ordemServicoId);
        entity.setCriadoEm(LocalDateTime.now(clock));
        repository.save(entity);
    }
}
