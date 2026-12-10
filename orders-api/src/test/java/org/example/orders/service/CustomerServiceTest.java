package org.example.orders.service;

import org.example.orders.domain.Customer;
import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.CustomerRepository;
import org.example.orders.web.dto.CustomerDtos.CreateCustomerRequest;
import org.example.orders.web.dto.CustomerDtos.CustomerResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.example.orders.TestData.customer;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    CustomerRepository customerRepository;
    @InjectMocks
    CustomerService customerService;

    @Test
    void createsCustomerWithNormalizedEmail() {
        when(customerRepository.existsByEmailIgnoreCase("carol@example.com")).thenReturn(false);
        when(customerRepository.save(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerResponse response = customerService.create(
                new CreateCustomerRequest("Carol", "  Carol@Example.com ", null));

        assertThat(response.email()).isEqualTo("carol@example.com");
        assertThat(response.username()).isNull();
    }

    @Test
    void rejectsDuplicateEmail() {
        when(customerRepository.existsByEmailIgnoreCase("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> customerService.create(
                new CreateCustomerRequest("Alice", "alice@example.com", null)))
                .isInstanceOf(DuplicateResourceException.class);
        verify(customerRepository, never()).save(any());
    }

    @Test
    void rejectsDuplicateUsername() {
        when(customerRepository.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);
        when(customerRepository.existsByUsername("alice")).thenReturn(true);

        assertThatThrownBy(() -> customerService.create(
                new CreateCustomerRequest("Other", "new@example.com", "alice")))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("username");
    }

    @Test
    void customerCanReadOwnProfileButNotOthers() {
        when(customerRepository.findById(1L)).thenReturn(Optional.of(customer(1L, "alice")));
        when(customerRepository.findById(2L)).thenReturn(Optional.of(customer(2L, null)));

        assertThat(customerService.get(1L, Requester.customer("alice")).id()).isEqualTo(1L);
        assertThatThrownBy(() -> customerService.get(2L, Requester.customer("alice")))
                .isInstanceOf(NotFoundException.class);
        assertThat(customerService.get(2L, Requester.admin("admin")).id()).isEqualTo(2L);
    }

    @Test
    void currentProfileIsResolvedByUsername() {
        when(customerRepository.findByUsername("alice")).thenReturn(Optional.of(customer(1L, "alice")));
        when(customerRepository.findByUsername("admin")).thenReturn(Optional.empty());

        assertThat(customerService.getCurrent(Requester.customer("alice")).id()).isEqualTo(1L);
        assertThatThrownBy(() -> customerService.getCurrent(Requester.admin("admin")))
                .isInstanceOf(NotFoundException.class);
    }
}
