package org.example.apitests.support;

import java.util.List;

/**
 * One test run: the {@link ApiEnvironment} plus, unless {@code DB_CHECKS=false}, the {@link DbGuard} baseline.
 * Closing it cleans up and checks the database first, then stops the containers, and finally throws if the
 * database differs from the baseline, so the run fails.
 */
final class TestRun implements AutoCloseable {

    private final ApiEnvironment environment;
    private final DbGuard guard;

    private TestRun(ApiEnvironment environment, DbGuard guard) {
        this.environment = environment;
        this.guard = guard;
    }

    static TestRun start() {
        ApiEnvironment environment = ApiEnvironment.create();
        TestConfig.use(environment);
        if (!TestConfig.dbChecksEnabled()) {
            System.out.println("[api-tests] DB_CHECKS=false: no database baseline, cleanup or final check");
            return new TestRun(environment, null);
        }
        try {
            return new TestRun(environment, DbGuard.baseline());
        } catch (RuntimeException e) {
            environment.close();
            throw e;
        }
    }

    ApiEnvironment environment() {
        return environment;
    }

    @Override
    public void close() {
        List<String> differences = List.of();
        try {
            if (guard != null) {
                differences = guard.cleanUpAndVerify();
            }
        } catch (RuntimeException e) {
            differences = List.of("database check failed: " + e.getMessage());
        } finally {
            environment.close();
        }
        if (!differences.isEmpty()) {
            String message = "The test run did not leave the database as it found it:\n  - "
                    + String.join("\n  - ", differences);
            System.err.println("[api-tests] " + message);
            throw new AssertionError(message);
        }
        if (guard != null) {
            System.out.println("[api-tests] DB check passed: row counts and seeded rows equal the baseline");
        }
    }
}
