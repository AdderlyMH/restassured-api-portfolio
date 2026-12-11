package org.example.apitests.customers;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.restassured.common.mapper.TypeRef;
import org.example.apitests.model.Customer;
import org.example.apitests.model.FieldError;
import org.example.apitests.model.PageResponse;
import org.example.apitests.model.Problem;
import org.example.apitests.support.ApiTest;
import org.example.apitests.support.SeedData;
import org.example.apitests.support.TestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.example.apitests.support.Schemas.CUSTOMER;
import static org.example.apitests.support.Schemas.PAGE;
import static org.example.apitests.support.Schemas.PROBLEM;
import static org.example.apitests.support.Schemas.matches;
import static org.example.apitests.support.Specs.anonymous;
import static org.example.apitests.support.Specs.as;
import static org.example.apitests.support.Specs.asAdmin;
import static org.example.apitests.support.Specs.asAlice;
import static org.example.apitests.support.Specs.forbidden;
import static org.example.apitests.support.Specs.notFound;
import static org.example.apitests.support.Specs.problem;
import static org.example.apitests.support.Specs.success;
import static org.example.apitests.support.Specs.unauthorized;
import static org.example.apitests.support.Specs.validationError;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.params.provider.Arguments.arguments;

@ApiTest
@Epic("orders-api")
@Feature("Customers")
@DisplayName("Customers API")
class CustomersApiTest {

    @Test
    @Tag("smoke")
    @DisplayName("POST /customers as admin creates a customer (201, Location, normalised email)")
    void adminCreatesCustomer() {
        var request = TestData.customer().withUsername();
        Map<String, Object> body = request.body();
        String mixedCaseEmail = ((String) body.get("email")).toUpperCase(Locale.ROOT);
        body.put("email", mixedCaseEmail);

        Customer created = asAdmin().body(body)
                .post("/customers")
                .then().spec(success(201))
                .body(matches(CUSTOMER))
                .extract().as(Customer.class);

        assertThat(created.id()).isPositive();
        assertThat(created.name()).isEqualTo(body.get("name"));
        assertThat(created.email()).isEqualTo(mixedCaseEmail.toLowerCase(Locale.ROOT));
        assertThat(created.username()).isEqualTo(body.get("username"));
        assertThat(created.createdAt()).isNotNull();
    }

    @Test
    @Tag("smoke")
    @DisplayName("POST /customers returns a Location header pointing at the new customer")
    void createReturnsLocation() {
        var response = asAdmin().body(TestData.customer().body()).post("/customers");
        Customer created = response.then().spec(success(201)).extract().as(Customer.class);
        assertThat(response.header("Location")).endsWith("/customers/" + created.id());
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /customers/{id} as admin returns the customer; username is omitted when there is none")
    void adminGetsCustomerById() {
        Customer created = TestData.customer().create();

        Customer fetched = asAdmin().get("/customers/{id}", created.id())
                .then().spec(success(200))
                .body(matches(CUSTOMER))
                .body("$", not(hasKey("username")))
                .extract().as(Customer.class);

        // POST echoes a nanosecond createdAt; PostgreSQL stores (rounded) microseconds
        assertThat(fetched).usingRecursiveComparison().ignoringFields("createdAt").isEqualTo(created);
        assertThat(fetched.createdAt()).isCloseTo(created.createdAt(), within(1, ChronoUnit.MICROS));
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /customers as admin returns a sorted page")
    void adminListsCustomers() {
        PageResponse<Customer> page = asAdmin()
                .queryParam("page", 0).queryParam("size", 5).queryParam("sort", "id,asc")
                .get("/customers")
                .then().spec(success(200))
                .body(matches(PAGE))
                .extract().as(new TypeRef<>() {
                });

        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(5);
        assertThat(page.sort()).isEqualTo("id: ASC");
        assertThat(page.content()).hasSizeBetween(2, 5);
        assertThat(page.content()).extracting(Customer::id).isSorted();
        assertThat(page.totalElements()).isGreaterThanOrEqualTo(2);
        assertThat(page.totalPages()).isEqualTo((int) Math.ceil(page.totalElements() / 5.0));
        // Seeded customers have the lowest ids, so they are on the first page sorted by id
        assertThat(page.content()).extracting(Customer::email)
                .contains(SeedData.ALICE_EMAIL, SeedData.BOB_EMAIL);
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers defaults to page 0, size 20, sorted by id")
    void listDefaults() {
        asAdmin().get("/customers")
                .then().spec(success(200))
                .body("page", equalTo(0))
                .body("size", equalTo(20))
                .body("sort", equalTo("id: ASC"));
    }

    @Test
    @Tag("smoke")
    @DisplayName("GET /customers/me as alice returns the seeded Alice Smith profile")
    void aliceGetsOwnProfile() {
        Customer me = asAlice().get("/customers/me")
                .then().spec(success(200))
                .body(matches(CUSTOMER))
                .extract().as(Customer.class);

        assertThat(me.name()).isEqualTo(SeedData.ALICE_NAME);
        assertThat(me.email()).isEqualTo(SeedData.ALICE_EMAIL);
        assertThat(me.username()).isEqualTo("alice");
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers/{id} as alice returns her own profile")
    void aliceGetsHerselfById() {
        long aliceId = SeedData.aliceCustomerId();
        asAlice().get("/customers/{id}", aliceId)
                .then().spec(success(200))
                .body("email", equalTo(SeedData.ALICE_EMAIL));
    }

    static Stream<Arguments> invalidCustomers() {
        return Stream.of(
                arguments("blank name", TestData.customer().name(" "), "name", "must not be blank"),
                arguments("missing name", TestData.customer().name(null), "name", "must not be blank"),
                arguments("bad email", TestData.customer().email("not-an-email"), "email",
                        "must be a well-formed email address"),
                arguments("missing email", TestData.customer().email(null), "email", "must not be blank"),
                arguments("upper-case username", TestData.customer().username("Bad Name"), "username",
                        "must contain only lowercase letters, digits, '.', '_' or '-'"),
                arguments("too short username", TestData.customer().username("ab"), "username",
                        "size must be between 3 and 50"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCustomers")
    @Tag("regression")
    @DisplayName("POST /customers with an invalid field returns 400 validation-error")
    void invalidCustomerIsRejected(String description, TestData.CustomerBuilder customer, String field,
                                   String message) {
        Problem problem = asAdmin().body(customer.body())
                .post("/customers")
                .then().spec(validationError("/customers"))
                .body(matches(PROBLEM))
                .extract().as(Problem.class);

        assertThat(problem.detail()).isEqualTo("Request body is invalid");
        assertThat(problem.errors()).containsExactly(new FieldError(field, message));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers lists every invalid field, sorted by field name")
    void allInvalidFieldsAreReported() {
        Problem problem = asAdmin().body(Map.of("name", "", "email", "nope", "username", "X"))
                .post("/customers")
                .then().spec(validationError("/customers"))
                .extract().as(Problem.class);

        assertThat(problem.errors()).extracting(FieldError::field)
                .containsExactly("email", "name", "username", "username");
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers with an existing email (any case) returns 409 duplicate-resource")
    void duplicateEmailIsRejected() {
        Customer existing = TestData.customer().create();

        asAdmin().body(TestData.customer().email(existing.email().toUpperCase(Locale.ROOT)).body())
                .post("/customers")
                .then().spec(problem(409, "duplicate-resource", "Resource already exists", "/customers"))
                .body("detail", endsWith(existing.email() + " already exists"));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers as alice returns 403")
    void aliceCannotCreateCustomer() {
        asAlice().body(TestData.customer().body())
                .post("/customers")
                .then().spec(forbidden("/customers"))
                .body(matches(PROBLEM));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers as alice returns 403")
    void aliceCannotListCustomers() {
        asAlice().get("/customers")
                .then().spec(forbidden("/customers"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers/{id} of another customer as alice returns 404 (not 403)")
    void aliceCannotSeeBob() {
        long bob = SeedData.bobCustomerId();
        asAlice().get("/customers/{id}", bob)
                .then().spec(notFound("/customers/" + bob));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers/{id} with an unknown id returns 404")
    void unknownCustomer() {
        asAdmin().get("/customers/{id}", Long.MAX_VALUE)
                .then().spec(notFound("/customers/" + Long.MAX_VALUE))
                .body(matches(PROBLEM))
                .body("detail", equalTo("Customer " + Long.MAX_VALUE + " not found"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers/me as admin returns 404: admin has no customer profile")
    void adminHasNoProfile() {
        asAdmin().get("/customers/me")
                .then().spec(notFound("/customers/me"));
    }

    @Test
    @Tag("regression")
    @DisplayName("GET /customers/me without credentials returns 401")
    void meWithoutCredentials() {
        anonymous().get("/customers/me")
                .then().spec(unauthorized("/customers/me"))
                .body(matches(PROBLEM));
    }

    @Test
    @Tag("regression")
    @DisplayName("POST /customers with a wrong password returns 401")
    void createWithWrongPassword() {
        as("admin", "wrong-password").body(TestData.customer().body())
                .post("/customers")
                .then().spec(unauthorized("/customers"));
    }
}
