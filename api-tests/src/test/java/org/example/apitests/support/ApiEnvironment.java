package org.example.apitests.support;

import com.github.dockerjava.api.exception.NotFoundException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;

/**
 * The running API plus its database: either external ({@code BASE_URL}) or two containers on one network.
 * Closing it stops the containers (Ryuk would also reap them when the JVM exits).
 */
final class ApiEnvironment implements AutoCloseable {

    static final String API_IMAGE = "orders-api:local";
    // Same exact tag as docker-compose.yml and test-support's PostgresTestcontainersConfiguration (this module may not
    // depend on test-support); PostgresImageConsistencyTest in test-support fails the build when they differ.
    static final String POSTGRES_IMAGE = "postgres:18.7";

    private static final String DB_NAME = "orders";
    private static final String DB_ALIAS = "postgres";

    private final String baseUrl;
    private final String jdbcUrl;
    private final String dbUsername;
    private final String dbPassword;
    private final List<AutoCloseable> resources;

    private ApiEnvironment(String baseUrl, String jdbcUrl, String dbUsername, String dbPassword,
                           List<AutoCloseable> resources) {
        this.baseUrl = baseUrl;
        this.jdbcUrl = jdbcUrl;
        this.dbUsername = dbUsername;
        this.dbPassword = dbPassword;
        this.resources = resources;
    }

    static ApiEnvironment create() {
        return TestConfig.externalBaseUrl()
                .map(ApiEnvironment::external)
                .orElseGet(ApiEnvironment::containers);
    }

    private static ApiEnvironment external(String baseUrl) {
        System.out.printf("[api-tests] Using external API at %s%n", baseUrl);
        return new ApiEnvironment(baseUrl,
                TestConfig.setting(TestConfig.DB_URL, TestConfig.DEFAULT_JDBC_URL),
                TestConfig.setting(TestConfig.DB_USERNAME, TestConfig.DEFAULT_DB_USERNAME),
                TestConfig.setting(TestConfig.DB_PASSWORD, TestConfig.DEFAULT_DB_PASSWORD),
                List.of());
    }

    private static ApiEnvironment containers() {
        requireApiImage();

        Network network = Network.newNetwork();
        GenericContainer<?> postgres = new GenericContainer<>(DockerImageName.parse(POSTGRES_IMAGE))
                .withNetwork(network)
                .withNetworkAliases(DB_ALIAS)
                .withEnv("POSTGRES_DB", DB_NAME)
                .withEnv("POSTGRES_USER", TestConfig.DEFAULT_DB_USERNAME)
                .withEnv("POSTGRES_PASSWORD", TestConfig.DEFAULT_DB_PASSWORD)
                .withExposedPorts(5432)
                // The entrypoint restarts the server once after initdb, hence the second "ready" line
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2)
                        .withStartupTimeout(Duration.ofMinutes(2)));

        GenericContainer<?> api = new GenericContainer<>(DockerImageName.parse(API_IMAGE))
                .withImagePullPolicy(image -> false) // local-only image, never pull
                .withNetwork(network)
                .withEnv("DB_URL", "jdbc:postgresql://%s:5432/%s".formatted(DB_ALIAS, DB_NAME))
                .withEnv("DB_USERNAME", TestConfig.DEFAULT_DB_USERNAME)
                .withEnv("DB_PASSWORD", TestConfig.DEFAULT_DB_PASSWORD)
                .withExposedPorts(8080)
                .dependsOn(postgres)
                .waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(3)));

        long start = System.nanoTime();
        try {
            api.start(); // starts postgres first (dependsOn)
        } catch (RuntimeException e) {
            api.stop();
            postgres.stop();
            network.close();
            throw e;
        }
        String baseUrl = "http://%s:%d".formatted(api.getHost(), api.getMappedPort(8080));
        String jdbcUrl = "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(), postgres.getMappedPort(5432),
                DB_NAME);
        System.out.printf("[api-tests] Started %s at %s and %s at %s in %d s%n", API_IMAGE, baseUrl,
                POSTGRES_IMAGE, jdbcUrl, Duration.ofNanos(System.nanoTime() - start).toSeconds());

        // Close order: API, then database, then network
        return new ApiEnvironment(baseUrl, jdbcUrl, TestConfig.DEFAULT_DB_USERNAME, TestConfig.DEFAULT_DB_PASSWORD,
                List.of(api::stop, postgres::stop, network::close));
    }

    private static void requireApiImage() {
        if (!DockerClientFactory.instance().isDockerAvailable()) {
            throw new IllegalStateException("Docker is not available. Start Docker, or set BASE_URL "
                    + "(e.g. -DBASE_URL=http://localhost:8080) to test an already running API.");
        }
        try {
            DockerClientFactory.instance().client().inspectImageCmd(API_IMAGE).exec();
        } catch (NotFoundException e) {
            throw new IllegalStateException("Docker image %s not found. Build it first with: docker compose build api"
                    .formatted(API_IMAGE));
        }
    }

    String baseUrl() {
        return baseUrl;
    }

    String jdbcUrl() {
        return jdbcUrl;
    }

    String dbUsername() {
        return dbUsername;
    }

    String dbPassword() {
        return dbPassword;
    }

    @Override
    public void close() {
        for (AutoCloseable resource : resources) {
            try {
                resource.close();
            } catch (Exception e) {
                System.err.printf("[api-tests] Failed to stop a test container: %s%n", e);
            }
        }
    }
}
