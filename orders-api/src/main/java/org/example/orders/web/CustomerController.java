package org.example.orders.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.example.orders.service.CustomerService;
import org.example.orders.service.Requester;
import org.example.orders.web.dto.CustomerDtos.CreateCustomerRequest;
import org.example.orders.web.dto.CustomerDtos.CustomerResponse;
import org.example.orders.web.dto.PageResponse;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/customers")
@Tag(name = "Customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a customer (admin)")
    public ResponseEntity<CustomerResponse> create(@Valid @RequestBody CreateCustomerRequest request) {
        CustomerResponse created = customerService.create(request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri()).body(created);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List customers (admin)")
    public PageResponse<CustomerResponse> list(@ParameterObject @PageableDefault(size = 20, sort = "id") Pageable pageable) {
        return customerService.list(pageable);
    }

    @GetMapping("/me")
    @Operation(summary = "Get the customer profile of the logged-in user")
    public CustomerResponse me(Authentication authentication) {
        return customerService.getCurrent(Requester.from(authentication));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a customer by id (admins: any; customers: only themselves)")
    public CustomerResponse get(@PathVariable Long id, Authentication authentication) {
        return customerService.get(id, Requester.from(authentication));
    }
}
