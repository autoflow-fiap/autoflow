package com.autoflow.infrastructure.persistence.adapters;

import com.autoflow.domain.cliente.ClienteStatus;
import com.autoflow.domain.usuario.RoleEnum;
import com.autoflow.domain.usuario.Usuario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DeleteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAuthDynamoDbAdapterTest {

    @Mock
    private DynamoDbClient dynamoDbClient;

    private UserAuthDynamoDbAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new UserAuthDynamoDbAdapter(
                dynamoDbClient, "auth-credentials", "test-only-hmac-secret");
    }

    @Test
    void deveSalvarCredencialComCpfHmacEHashDeSenha() {
        Usuario usuario = usuario();

        adapter.save(usuario);

        var requestCaptor = org.mockito.ArgumentCaptor.forClass(PutItemRequest.class);
        verify(dynamoDbClient).putItem(requestCaptor.capture());
        PutItemRequest request = requestCaptor.getValue();

        assertEquals("auth-credentials", request.tableName());
        assertEquals(Map.of(
                "cpfCnpj", AttributeValue.builder()
                        .s("CPF#2410f5b9b11a4bc66b51f7e215d96b94593bccbcc273c2b8756677cf181df47a")
                        .build(),
                "userId", AttributeValue.builder().s("usr-12345").build(),
                "passwordHash", AttributeValue.builder().s("$2b$12$hash_bcrypt").build(),
                "role", AttributeValue.builder().s("CLIENTE").build(),
                "status", AttributeValue.builder().s("ACTIVE").build()
        ), request.item());
    }

    @Test
    void deveAtualizarStatusEExcluirCredencialPeloHashDoCpf() {
        Usuario usuario = usuario();

        adapter.save(usuario, ClienteStatus.INATIVO);
        adapter.delete(usuario);

        var putCaptor = org.mockito.ArgumentCaptor.forClass(PutItemRequest.class);
        var deleteCaptor = org.mockito.ArgumentCaptor.forClass(DeleteItemRequest.class);
        verify(dynamoDbClient).putItem(putCaptor.capture());
        verify(dynamoDbClient).deleteItem(deleteCaptor.capture());

        assertEquals("INACTIVE", putCaptor.getValue().item().get("status").s());
        assertEquals("CPF#2410f5b9b11a4bc66b51f7e215d96b94593bccbcc273c2b8756677cf181df47a",
                deleteCaptor.getValue().key().get("cpfCnpj").s());
        assertEquals("auth-credentials", deleteCaptor.getValue().tableName());
    }

    @Test
    void deveSubstituirChaveQuandoCpfMudar() {
        Usuario usuario = usuario();
        usuario.setCpfCnpj("987.654.321-00");

        adapter.save(usuario, ClienteStatus.ATIVO, "123.456.789-01");

        var putCaptor = org.mockito.ArgumentCaptor.forClass(PutItemRequest.class);
        var deleteCaptor = org.mockito.ArgumentCaptor.forClass(DeleteItemRequest.class);
        verify(dynamoDbClient).putItem(putCaptor.capture());
        verify(dynamoDbClient).deleteItem(deleteCaptor.capture());
        assertEquals("CPF#2410f5b9b11a4bc66b51f7e215d96b94593bccbcc273c2b8756677cf181df47a",
                deleteCaptor.getValue().key().get("cpfCnpj").s());
        assertEquals("CPF#ea7c8ed07bf697f95ce37426eacca60c4f26e571bb14319f5664de66ea5d13b0",
                putCaptor.getValue().item().get("cpfCnpj").s());
    }

    private Usuario usuario() {
        Usuario usuario = new Usuario();
        usuario.setId(12345L);
        usuario.setCpfCnpj("123.456.789-01");
        usuario.setSenha("$2b$12$hash_bcrypt");
        usuario.setRole(RoleEnum.CLIENTE);
        return usuario;
    }
}
