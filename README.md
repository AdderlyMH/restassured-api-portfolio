# restassured-api-portfolio

A Spring Boot orders service and a black-box REST Assured test suite that exercises it purely over HTTP.

| Module         | What it is |
|----------------|------------|
| `orders-api`   | Spring Boot 4 / Java 25 service: customers, products with stock, orders with a status lifecycle, on PostgreSQL 18. HTTP Basic security, RFC 9457 problem details. |
| `test-support` | Spring test infrastructure (Testcontainers `@ServiceConnection`) used by orders-api's own tests. |
| `api-tests`    | REST Assured 7 + JUnit 6 + Allure suite against the running API (Maven profile `api-tests`). |

## Prerequisites

- JDK 25 (`JAVA_HOME`), Docker. Maven comes with the wrapper (`mvnw.cmd` / `mvnw`).

## orders-api

```powershell
.\mvnw.cmd verify                 # build + orders-api unit, slice and Testcontainers tests
docker compose up -d --build      # API on http://localhost:8080, Postgres on host port 5433
```

- Swagger UI: http://localhost:8080/swagger-ui.html, health: http://localhost:8080/actuator/health
- Users: `admin`/`admin123` (ADMIN), `alice`/`alice123` (CUSTOMER, linked to the seeded customer Alice Smith)
- Manual requests: `docs/orders.http` (IntelliJ HTTP Client)

## api-tests

Black-box tests for all 12 endpoints: happy paths, Bean Validation errors (400 with field errors),
401/403/404 (including 404 rather than 403 for another customer's order), 409 insufficient stock and invalid
status transitions, the CREATED → PAID → SHIPPED / CANCELLED lifecycle with stock restoration, paging,
sorting and filtering, and JSON Schema contracts. Responses are deserialised into Java records for
field-level AssertJ checks; money is compared exactly as `BigDecimal`.

```powershell
# 1) Containers mode: the suite starts postgres:18 + orders-api:local itself (Docker only)
docker compose build api
.\mvnw.cmd -Papi-tests -pl api-tests -am verify

# 2) Against an already running API
docker compose up -d
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080"

# Only the smoke tests (tags: smoke, regression)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dgroups=smoke"

# Allure report of the last run (downloads the Allure 2 command line; no Node.js)
.\mvnw.cmd -Papi-tests -pl api-tests allure:serve
```

`BASE_URL` can also be an environment variable. For direct database checks, `TestConfig` exposes the JDBC
URL and credentials: the test container's, or `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` (default
`jdbc:postgresql://localhost:5433/orders`, `orders`/`orders`) when `BASE_URL` is set.

How the suite stays reliable when run in parallel and repeatedly against the same database:

- Every test creates its own customers and products through the API (unique SKUs, names, emails); anything
  that depends on stock uses its own product with a known stock. Seeded products are never ordered from.
- Seeded ids (alice, Bob Jones and his PAID order) are looked up through the API, not hard-coded.
- Shared lists are never asserted by exact totals, only by the ids a test created and by the page envelope's
  internal consistency.

Layout:

```
api-tests/src/test/java/org/example/apitests/
  support/    TestConfig, ApiEnvironment(+Extension), @ApiTest, Specs, TestData, SeedData, Schemas, Users
  model/      response records (Customer, Product, Order, PageResponse, Problem, ...)
  customers/  products/  orders/      tests
api-tests/src/test/resources/
  schemas/    customer, product, order, page, problem (JSON Schema 2020-12)
  junit-platform.properties           parallel classes
```
