package org.example.testsupport;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a PostgreSQL 18 container and wires it into the Spring context as the datasource
 * via {@link ServiceConnection}. Import it into any Spring test that needs a real database:
 * {@code @Import(PostgresTestcontainersConfiguration.class)}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestcontainersConfiguration {

    /**
     * Same exact tag as docker-compose.yml and api-tests' {@code ApiEnvironment.POSTGRES_IMAGE}
     * (api-tests may not depend on this module); {@code PostgresImageConsistencyTest} checks all three.
     */
    public static final DockerImageName POSTGRES_IMAGE = DockerImageName.parse("postgres:18.7");

    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(POSTGRES_IMAGE);
    }
}
