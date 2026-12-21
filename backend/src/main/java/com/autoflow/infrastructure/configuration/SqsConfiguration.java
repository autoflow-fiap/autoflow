package com.autoflow.infrastructure.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

import java.net.URI;

@Configuration
public class SqsConfiguration {
    @Bean
    public SqsClient sqsClient(
            @Value("${aws.region:us-east-1}") String region,
            @Value("${app.sqs.endpoint:}") String endpoint) {
        SqsClientBuilder builder = SqsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(DefaultCredentialsProvider.create());
        if (endpoint != null && !endpoint.isBlank()) {
            // ElasticMQ local não valida credenciais; evita depender da cadeia padrão da AWS.
            builder.endpointOverride(URI.create(endpoint))
                    .credentialsProvider(AnonymousCredentialsProvider.create());
        }
        return builder.build();
    }
}
