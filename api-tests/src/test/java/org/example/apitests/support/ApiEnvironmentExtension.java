package org.example.apitests.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Starts the {@link ApiEnvironment} once per test run, shared by all test classes (also when classes run in
 * parallel). It lives in the root context's store, so JUnit closes it after the last test.
 */
public final class ApiEnvironmentExtension implements BeforeAllCallback {

    private static final ExtensionContext.Namespace NAMESPACE =
            ExtensionContext.Namespace.create(ApiEnvironmentExtension.class);
    private static final Object LOCK = new Object();

    @Override
    public void beforeAll(ExtensionContext context) {
        synchronized (LOCK) {
            ApiEnvironment env = context.getRoot().getStore(NAMESPACE)
                    .computeIfAbsent(ApiEnvironment.class, key -> ApiEnvironment.create(), ApiEnvironment.class);
            TestConfig.use(env);
        }
    }
}
