package com.campusx.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Real infrastructure for tests. @ServiceConnection tells Spring Boot to read the container's
 * host/port/credentials and wire the matching client to it, so no URLs are hard-coded in tests.
 * Spring caches the test context, so the containers start once per test run, not once per class.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    /** Replaces the SMTP sender (Spring Boot backs off when a JavaMailSender bean exists). */
    @Bean
    RecordingMailSender mailSender() {
        return new RecordingMailSender();
    }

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

    /** LocalStack community edition emulating S3 (pinned: newer images need a LocalStack licence). */
    @Bean
    GenericContainer<?> localStackContainer() {
        return new GenericContainer<>("localstack/localstack:4.9")
                .withEnv("SERVICES", "s3")
                .withExposedPorts(4566)
                .waitingFor(Wait.forHttp("/_localstack/health").forPort(4566));
    }

    /** DynamoDB and S3 have no @ServiceConnection support, so we point our own properties at the containers. */
    @Bean
    DynamicPropertyRegistrar awsProperties(GenericContainer<?> dynamoDbContainer, GenericContainer<?> localStackContainer) {
        return registry -> {
            String s3 = "http://" + localStackContainer.getHost() + ":" + localStackContainer.getMappedPort(4566);
            registry.add("campusx.aws.s3-endpoint", () -> s3);
            registry.add("campusx.aws.s3-public-endpoint", () -> s3);
            registry.add("campusx.aws.dynamodb-endpoint",
                    () -> "http://" + dynamoDbContainer.getHost() + ":" + dynamoDbContainer.getMappedPort(8000));
            registry.add("campusx.aws.create-tables", () -> "true");
        };
    }
}
