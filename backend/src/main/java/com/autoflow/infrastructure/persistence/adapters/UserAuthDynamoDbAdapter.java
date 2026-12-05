package com.autoflow.infrastructure.persistence.adapters;

import com.autoflow.application.gateway.UserAuthGateway;
import com.autoflow.domain.cliente.ClienteStatus;
import com.autoflow.domain.usuario.Usuario;
import com.autoflow.infrastructure.persistence.entity.usuario.UserAuthEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;

@Component
public class UserAuthDynamoDbAdapter implements UserAuthGateway {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String ACTIVE = "ACTIVE";
    private static final String INACTIVE = "INACTIVE";

    private final DynamoDbClient dynamoDbClient;
    private final String tableName;
    private final SecretKeySpec hmacKey;

    public UserAuthDynamoDbAdapter(
            DynamoDbClient dynamoDbClient,
            @Value("${app.auth-dynamodb.table-name}") String tableName,
            @Value("${app.auth-dynamodb.cpf-hmac-secret}") String cpfHmacSecret) {
        if (tableName.isBlank()) {
            throw new IllegalArgumentException("AUTH_DYNAMODB_TABLE não pode estar vazio");
        }
        if (cpfHmacSecret.isBlank()) {
            throw new IllegalArgumentException("AUTH_CPF_HMAC_SECRET não pode estar vazio");
        }
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
        this.hmacKey = new SecretKeySpec(cpfHmacSecret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
    }

    @Override
    public void save(Usuario usuario) {
        save(usuario, ACTIVE);
    }

    @Override
    public void save(Usuario usuario, ClienteStatus clienteStatus) {
        save(usuario, toCredentialStatus(clienteStatus));
    }

    @Override
    public void save(Usuario usuario, ClienteStatus clienteStatus, String previousCpfCnpj) {
        save(usuario, clienteStatus);
        if (previousCpfCnpj != null && !sameCpf(previousCpfCnpj, usuario.getCpfCnpj())) {
            deleteByCpfCnpj(previousCpfCnpj);
        }
    }

    @Override
    public void delete(Usuario usuario) {
        deleteByCpfCnpj(usuario.getCpfCnpj());
    }

    private void save(Usuario usuario, String status) {
        Objects.requireNonNull(usuario.getId(), "O usuário precisa estar persistido antes da sincronização");
        if (usuario.getSenha() == null || usuario.getSenha().isBlank()) {
            throw new IllegalStateException("O usuário não possui passwordHash para sincronizar");
        }
        if (usuario.getRole() == null) {
            throw new IllegalStateException("O usuário não possui role para sincronizar");
        }

        UserAuthEntity item = new UserAuthEntity();
        item.setCpfCnpj("CPF#" + hmacCpf(usuario.getCpfCnpj()));
        item.setUserId("usr-" + usuario.getId());
        item.setPasswordHash(usuario.getSenha());
        item.setRole(usuario.getRole().name());
        item.setStatus(status);

        dynamoDbClient.putItem(PutItemRequest.builder()
                .tableName(tableName)
                .item(Map.of(
                        "cpfCnpj", stringAttribute(item.getCpfCnpj()),
                        "userId", stringAttribute(item.getUserId()),
                        "passwordHash", stringAttribute(item.getPasswordHash()),
                        "role", stringAttribute(item.getRole()),
                        "status", stringAttribute(item.getStatus())))
                .build());
    }

    private void deleteByCpfCnpj(String cpfCnpj) {
        dynamoDbClient.deleteItem(DeleteItemRequest.builder()
                .tableName(tableName)
                .key(Map.of("cpfCnpj", stringAttribute("CPF#" + hmacCpf(cpfCnpj))))
                .build());
    }

    private String hmacCpf(String cpfCnpj) {
        String normalizedCpf = cpfCnpj == null ? "" : cpfCnpj.replaceAll("\\D", "");
        if (normalizedCpf.isBlank()) {
            throw new IllegalArgumentException("CPF/CNPJ inválido para gerar a chave de autenticação");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacKey);
            return HexFormat.of().formatHex(mac.doFinal(normalizedCpf.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Não foi possível gerar HMAC-SHA256 para o CPF/CNPJ", exception);
        }
    }

    private boolean sameCpf(String first, String second) {
        return Objects.equals(normalizeCpf(first), normalizeCpf(second));
    }

    private String normalizeCpf(String cpfCnpj) {
        return cpfCnpj == null ? "" : cpfCnpj.replaceAll("\\D", "");
    }

    private String toCredentialStatus(ClienteStatus status) {
        return status == ClienteStatus.INATIVO ? INACTIVE : ACTIVE;
    }

    private AttributeValue stringAttribute(String value) {
        return AttributeValue.builder().s(value).build();
    }
}
