package org.example.orders.service;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * The authenticated caller, decoupled from Spring Security so services stay easy to unit test.
 */
public record Requester(String username, boolean admin) {

    public static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    public static Requester admin(String username) {
        return new Requester(username, true);
    }

    public static Requester customer(String username) {
        return new Requester(username, false);
    }

    public static Requester from(Authentication authentication) {
        boolean admin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITY::equals);
        return new Requester(authentication.getName(), admin);
    }
}
