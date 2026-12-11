package org.example.apitests.support;

import java.util.Optional;

/**
 * Where the API under test lives.
 * <p>
 * {@code BASE_URL} (system property first, then environment variable) points the suite at an already running
 * API, e.g. {@code -DBASE_URL=http://localhost:8080} against {@code docker compose up -d}. The JDBC settings then
 * come from {@code DB_URL}, {@code DB_USERNAME}, {@code DB_PASSWORD} and default to the compose Postgres
 * ({@code jdbc:postgresql://localhost:5433/orders}, {@code orders}/{@code orders}).
 * <p>
 * Without {@code BASE_URL}, {@link ApiEnvironmentExtension} starts PostgreSQL and the {@code orders-api:local}
 * image with Testcontainers and the values below describe those containers.
 * <p>
 * {@code DB_CHECKS} (default {@code true}): {@code false} turns off the database baseline, the end-of-run cleanup
 * and its final check, for runs where the database cannot be reached. Combine it with
 * {@code -DexcludedGroups=db} so that no test opens a JDBC connection either.
 */
public final class TestConfig {

    public static final String BASE_URL = "BASE_URL";
    public static final String DB_URL = "DB_URL";
    public static final String DB_USERNAME = "DB_USERNAME";
    public static final String DB_PASSWORD = "DB_PASSWORD";
    public static final String DB_CHECKS = "DB_CHECKS";

    static final String DEFAULT_JDBC_URL = "jdbc:postgresql://localhost:5433/orders";
    static final String DEFAULT_DB_USERNAME = "orders";
    static final String DEFAULT_DB_PASSWORD = "orders";

    private static volatile ApiEnvironment environment;

    private TestConfig() {
    }

    /** The externally provided base URL, if any (no trailing slash). */
    public static Optional<String> externalBaseUrl() {
        return setting(BASE_URL).map(url -> url.endsWith("/") ? url.substring(0, url.length() - 1) : url);
    }

    public static String baseUrl() {
        return environment().baseUrl();
    }

    /** JDBC URL reachable from the test JVM (for direct database checks). */
    public static String jdbcUrl() {
        return environment().jdbcUrl();
    }

    public static String dbUsername() {
        return environment().dbUsername();
    }

    public static String dbPassword() {
        return environment().dbPassword();
    }

    /** {@code DB_CHECKS}: anything but {@code false} (case-insensitive) means enabled. */
    public static boolean dbChecksEnabled() {
        return setting(DB_CHECKS).map(value -> !value.equalsIgnoreCase("false")).orElse(true);
    }

    static String setting(String name, String defaultValue) {
        return setting(name).orElse(defaultValue);
    }

    static Optional<String> setting(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            value = System.getenv(name);
        }
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value.trim());
    }

    static void use(ApiEnvironment env) {
        environment = env;
    }

    private static ApiEnvironment environment() {
        ApiEnvironment env = environment;
        if (env == null) {
            throw new IllegalStateException(
                    "API environment not initialised: annotate the test class with @ApiTest");
        }
        return env;
    }
}
