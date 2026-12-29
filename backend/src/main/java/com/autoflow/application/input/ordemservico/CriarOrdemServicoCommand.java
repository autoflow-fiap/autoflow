package com.autoflow.application.input.ordemservico;

import com.autoflow.application.input.veiculo.VeiculoInput;

import java.util.List;

/** {@code chaveIdempotencia} é opcional: sem ela, cada chamada abre uma nova OS. */
public record CriarOrdemServicoCommand(
        String cpfCnpj,
        VeiculoInput veiculo,
        List<Long> servicoIds,
        String chaveIdempotencia) {

    public CriarOrdemServicoCommand(String cpfCnpj, VeiculoInput veiculo, List<Long> servicoIds) {
        this(cpfCnpj, veiculo, servicoIds, null);
    }
}
