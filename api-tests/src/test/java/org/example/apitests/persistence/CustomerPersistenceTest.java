package org.example.apitests.persistence;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import org.example.apitests.model.Customer;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.Db;
import org.example.apitests.support.Db.CustomerRow;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;

@ApiTest
@Tag("db")
@Epic("orders-api")
@Feature("Persistence: customers")
@DisplayName("Persistence: customers")
class CustomerPersistenceTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /customers stores name, email and username")
    void customerWithUsernameStored() {
        Customer created = TestData.customer().withUsername().create();

        CustomerRow row = Db.customer(created.id());
        assertThat(row.name()).isEqualTo(created.name());
        assertThat(row.email()).isEqualTo(created.email());
        assertThat(row.username()).isNotNull().isEqualTo(created.username());

        Customer reread = asAdmin().get("/customers/{id}", created.id())
                .then().spec(success(200)).extract().as(Customer.class);
        assertThat(reread.createdAt()).isEqualTo(row.createdAt());
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers without username stores username NULL")
    void customerWithoutUsernameStoresNull() {
        Customer created = TestData.customer().create();

        CustomerRow row = Db.findCustomerByEmail(created.email()).orElseThrow();
        assertThat(row.id()).isEqualTo(created.id());
        assertThat(row.username()).isNull();
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers with a duplicate email returns 409 and leaves exactly one row")
    void duplicateEmailLeavesOneRow() {
        Customer original = TestData.customer().create();

        asAdmin().body(TestData.customer().email(original.email()).body())
                .post("/customers")
                .then().spec(problem(409, "duplicate-resource", "Resource already exists", "/customers"));

        assertThat(Db.countCustomersWithEmail(original.email())).isEqualTo(1);
        assertThat(Db.customer(original.id()).name()).isEqualTo(original.name());
    }
}
