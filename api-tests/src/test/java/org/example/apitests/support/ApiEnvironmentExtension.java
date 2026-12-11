package org.example.apitests.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Starts the {@link TestRun} (API environment plus database baseline) once per test run, shared by all test
 * classes (also when classes run in parallel). It lives in the root context's store, so JUnit closes it after
 * the last test: that cleans up and checks the database, then stops the containers.
 */
public final class ApiEnvironmentExtension implements BeforeAllCallback {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(ApiEnvironmentExtension.class);
    private static final Object LOCK = new Object();

    @Override
    public void beforeAll(ExtensionContext context) {
        synchronized (LOCK) {
            TestRun run = context.getRoot().getStore(NAMESPACE)
                    .computeIfAbsent(TestRun.class, key -> TestRun.start(), TestRun.class);
            TestConfig.use(run.environment());
        }
    }
}
