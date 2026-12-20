package com.campusx.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Real infrastructure for tests. @ServiceConnection tells Spring Boot to read the container's
 * host/port/credentials and wire the matching client to it, so no URLs are hard-coded in tests.
 * Spring caches the test context, so the containers start once per test run, not once per class.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer("mysql:8.4");
    }

    /** name = "redis" tells Boot this generic container is a Redis server (spring.data.redis.*). */
    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    }

    /** Single-broker Kafka in KRaft mode (no ZooKeeper); sets spring.kafka.bootstrap-servers. */
    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer("apache/kafka:4.3.1");
    }

    @Bean
    GenericContainer<?> dynamoDbContainer() {
        return new GenericContainer<>("amazon/dynamodb-local:latest")
                .withCommand("-jar", "DynamoDBLocal.jar", "-inMemory", "-sharedDb")
                .withExposedPorts(8000);
    }

    /** DynamoDB has no @ServiceConnection support, so we point our own property at the container. */
    @Bean
    DynamicPropertyRegistrar dynamoDbProperties(GenericContainer<?> dynamoDbContainer) {
        return registry -> {
            registry.add("campusx.aws.dynamodb-endpoint",
                    () -> "http://" + dynamoDbContainer.getHost() + ":" + dynamoDbContainer.getMappedPort(8000));
            registry.add("campusx.aws.create-tables", () -> "true");
        };
    }
}
