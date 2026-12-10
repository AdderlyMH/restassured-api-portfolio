package org.example.orders.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.example.orders.domain.Customer;

import java.time.Instant;

public final class CustomerDtos {

    private CustomerDtos() {
    }

    public record CreateCustomerRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @Size(min = 3, max = 50) @Pattern(regexp = "^[a-z0-9._-]+$",
                    message = "must contain only lowercase letters, digits, '.', '_' or '-'") String username) {
    }

    public record CustomerResponse(Long id, String name, String email, String username, Instant createdAt) {

        public static CustomerResponse from(Customer customer) {
            return new CustomerResponse(customer.getId(), customer.getName(), customer.getEmail(),
                    customer.getUsername(), customer.getCreatedAt());
        }
    }
}
