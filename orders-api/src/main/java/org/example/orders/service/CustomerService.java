package org.example.orders.service;

import org.example.orders.domain.Customer;
import org.example.orders.error.DuplicateResourceException;
import org.example.orders.error.NotFoundException;
import org.example.orders.repository.CustomerRepository;
import org.example.orders.web.dto.CustomerDtos.CreateCustomerRequest;
import org.example.orders.web.dto.CustomerDtos.CustomerResponse;
import org.example.orders.web.dto.PageResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Transactional
    public CustomerResponse create(CreateCustomerRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (customerRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("A customer with email %s already exists".formatted(email));
        }
        if (request.username() != null && customerRepository.existsByUsername(request.username())) {
            throw new DuplicateResourceException(
                    "A customer with username %s already exists".formatted(request.username()));
        }
        Customer saved = customerRepository.save(new Customer(request.name().trim(), email, request.username()));
        return CustomerResponse.from(saved);
    }

    /** Admins can read any customer; customers only their own profile (others look like 404). */
    public CustomerResponse get(Long id, Requester requester) {
        Customer customer = customerRepository.findById(id)
                .filter(c -> requester.admin() || requester.username().equals(c.getUsername()))
                .orElseThrow(() -> new NotFoundException("Customer", id));
        return CustomerResponse.from(customer);
    }

    /** The customer profile linked to the logged-in user. */
    public CustomerResponse getCurrent(Requester requester) {
        return customerRepository.findByUsername(requester.username())
                .map(CustomerResponse::from)
                .orElseThrow(() -> new NotFoundException("Customer profile for user", requester.username()));
    }

    public PageResponse<CustomerResponse> list(Pageable pageable) {
        return PageResponse.from(customerRepository.findAll(pageable), CustomerResponse::from);
    }
}
