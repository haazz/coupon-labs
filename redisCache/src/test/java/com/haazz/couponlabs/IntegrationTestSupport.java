package com.haazz.couponlabs;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
public abstract class IntegrationTestSupport {

    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4.8");

    static final GenericContainer<?> redis = new GenericContainer<>(
        DockerImageName.parse("redis:8.6.1-alpine")).withExposedPorts(6379);

    static {
        mysql.start();
        redis.start();
    }

    @DynamicPropertySource
    static void infrastructureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("redis.address",
            () -> "redis://" + redis.getHost() + ":" + redis.getMappedPort(6379));
    }
}
