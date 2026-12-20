package com.campusx.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Real infrastructure for tests. @ServiceConnection tells Spring Boot to read the container's
 * host/port/credentials and wire the DataSource to it, so no URLs are hard-coded in tests.
 * Spring caches the test context, so the containers start once per test run, not once per class.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer("mysql:8.4");
    }
}
