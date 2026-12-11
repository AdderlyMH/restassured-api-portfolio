package org.example.apitests.support;

/** Logins configured in orders-api's SecurityConfig. */
public final class Users {

    public record User(String username, String password) {
    }

    /** ADMIN role, no customer profile. */
    public static final User ADMIN = new User("admin", "admin123");
    /** CUSTOMER role, linked to the seeded customer "Alice Smith" (username {@code alice}). */
    public static final User ALICE = new User("alice", "alice123");

    private Users() {
    }
}
