package com.autoflow.application.gateway;

import com.autoflow.domain.cliente.ClienteStatus;
import com.autoflow.domain.usuario.Usuario;

public interface UserAuthGateway {

    void save(Usuario usuario);

    void save(Usuario usuario, ClienteStatus clienteStatus);

    void save(Usuario usuario, ClienteStatus clienteStatus, String previousCpfCnpj);

    void delete(Usuario usuario);
}
