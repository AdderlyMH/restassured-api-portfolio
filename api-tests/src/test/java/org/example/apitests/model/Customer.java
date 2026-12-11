package org.example.apitests.model;

import java.time.Instant;

/** {@code CustomerResponse}; {@code username} is omitted from the JSON (null here) for customers without a login. */
public record Customer(Long id, String name, String email, String username, Instant createdAt) {
}
