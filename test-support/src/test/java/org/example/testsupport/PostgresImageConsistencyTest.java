package org.example.testsupport;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One PostgreSQL image everywhere: docker-compose.yml, this module's Testcontainers configuration and api-tests'
 * {@code ApiEnvironment} must name the same exact tag. api-tests may not depend on test-support, so its constant is
 * read from the source file. Runs in a plain {@code mvnw verify} (CI job {@code build}).
 */
class PostgresImageConsistencyTest {

    private static final Pattern EXACT_TAG = Pattern.compile("postgres:\\d+\\.\\d+");
    private static final Pattern COMPOSE_IMAGE = Pattern.compile("(?m)^\\s*image:\\s*[\"']?(postgres:[^\\s\"']+)");
    private static final Pattern API_TESTS_IMAGE = Pattern.compile("POSTGRES_IMAGE\\s*=\\s*\"([^\"]+)\"");
    private static final String API_ENVIRONMENT =
            "api-tests/src/test/java/org/example/apitests/support/ApiEnvironment.java";

    @Test
    void composeTestcontainersAndApiTestsUseTheSameExactPostgresImage() throws IOException {
        Path root = repoRoot();
        String compose = find(root.resolve("docker-compose.yml"), COMPOSE_IMAGE);
        String apiTests = find(root.resolve(API_ENVIRONMENT), API_TESTS_IMAGE);
        String testSupport = PostgresTestcontainersConfiguration.POSTGRES_IMAGE.asCanonicalNameString();

        assertThat(compose)
                .as("docker-compose.yml must pin an exact postgres tag such as postgres:18.7")
                .matches(EXACT_TAG);
        assertThat(testSupport)
                .as("PostgresTestcontainersConfiguration.POSTGRES_IMAGE must equal docker-compose.yml")
                .isEqualTo(compose);
        assertThat(apiTests)
                .as("ApiEnvironment.POSTGRES_IMAGE (%s) must equal docker-compose.yml", API_ENVIRONMENT)
                .isEqualTo(compose);
    }

    private static String find(Path file, Pattern pattern) throws IOException {
        Matcher matcher = pattern.matcher(Files.readString(file));
        assertThat(matcher.find()).as("no postgres image found in %s with %s", file, pattern).isTrue();
        return matcher.group(1);
    }

    /** Surefire runs in the module directory, an IDE may run in the repo root: walk up to the root. */
    private static Path repoRoot() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("docker-compose.yml")) && Files.isRegularFile(dir.resolve("mvnw"))) {
                return dir;
            }
        }
        throw new IllegalStateException("repository root (docker-compose.yml + mvnw) not found above "
                + Path.of("").toAbsolutePath());
    }
}
