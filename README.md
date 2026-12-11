# restassured-api-portfolio

[![CI](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml)
[![Nightly](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml)
[![Allure report](https://img.shields.io/badge/Allure-report-orange)](https://adderlymh.github.io/restassured-api-portfolio/)

A Spring Boot orders service, a black-box REST Assured test suite that exercises it purely over HTTP, and
consumer-driven contract tests (Pact) between it and a shipping consumer.

| Module              | What it is |
|---------------------|------------|
| `orders-api`        | Spring Boot 4 / Java 25 service: customers, products with stock, orders with a status lifecycle, on PostgreSQL 18. HTTP Basic security, RFC 9457 problem details. |
| `test-support`      | Spring test infrastructure (Testcontainers `@ServiceConnection`) used by orders-api's own tests. |
| `shipping-consumer` | Plain Java client of orders-api (no Spring) for a shipping service; its Pact tests record the contract orders-api must keep. |
| `api-tests`         | REST Assured 7 + JUnit 6 + Allure suite against the running API (Maven profile `api-tests`). |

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
field-level AssertJ checks; money is compared exactly as `BigDecimal`. Persistence tests (tag `db`) pair API
calls with plain-JDBC SQL assertions: rows, totals, stock, versions, rollback on 409, no rows on 400,
concurrent orders never overselling, and SQL-seeded rows read back through the API.

```powershell
# 1) Containers mode: the suite starts postgres:18 + orders-api:local itself (Docker only)
docker compose build api
.\mvnw.cmd -Papi-tests -pl api-tests -am verify

# 2) Against an already running API
docker compose up -d
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080"

# Only the smoke tests (tags: smoke, regression, db)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dgroups=smoke"

# Without the database checks (API only, e.g. when the database is not reachable)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080" "-DexcludedGroups=db" "-DDB_CHECKS=false"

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

Data strategy (database left as found, no TRUNCATE):

- At startup the suite records max(id) and count(*) of every table plus the seeded products and orders.
- After the last test it deletes every row above that watermark (orders, products, customers) and fails the
  build if counts or seeded rows differ. `BASE_URL` mode assumes nobody else writes to the database meanwhile.
- `-DDB_CHECKS=false` turns this off; add `-DexcludedGroups=db` to skip the SQL-backed tests as well.
- Class and method order are random; the seed is printed at startup, replay with
  `-Djunit.jupiter.execution.order.random.seed=<seed>`.

Layout:

```
api-tests/src/test/java/org/example/apitests/
  support/    TestConfig, ApiEnvironment(+Extension), TestRun, @ApiTest, Specs, TestData, SeedData, Schemas,
              Users, Db (JDBC rows/counts/seeding), DbGuard (baseline, cleanup, final check)
  model/      response records (Customer, Product, Order, PageResponse, Problem, ...)
  customers/  products/  orders/      tests
  persistence/                        API + SQL tests (tag db)
api-tests/src/test/resources/
  schemas/    customer, product, order, page, problem (JSON Schema 2020-12)
  junit-platform.properties           parallel classes, random class/method order
  logging.properties                  prints the random-order seed
```

## Contract tests

The api-tests prove that orders-api behaves as specified; they cannot tell which of that behaviour a client
actually relies on. Consumer-driven contracts close that gap: `shipping-consumer` (a plain Java client a shipping
service would use) records, with [Pact JVM](https://docs.pact.io/implementation_guides/jvm) 4.7.7, exactly the
requests it sends and the response fields it reads. orders-api then replays that pact against itself on every
PR. Renaming or dropping a field shipping reads (for example `customerId`) fails the provider verification even
though orders-api's own tests may still pass; adding fields, or changing ones nobody reads, does not.

- Consumer `shipping-service`, provider `orders-api`, Pact specification V4. The client is a tolerant reader: it
  models only `id`, `customerId`, `status`, `total`, `items[productId, sku, quantity]` and the page fields.
- Bodies use type/regex matchers; only status codes, order status values and problem type URIs are exact.
- Shipping needs an ADMIN user, but the pact holds no real credentials: `Authorization` is matched by the regex
  `Basic .+` with a `shipping:placeholder` example, and the provider test swaps in the real admin credentials.
- The provider test boots the real application on a random port (security filter chain, `GlobalExceptionHandler`)
  on a Testcontainers PostgreSQL 18 with the Flyway schema and seed. Provider states create a fresh customer,
  product and order per interaction; seeded rows are never modified.

| # | Provider state | Request | Expected response |
|---|----------------|---------|-------------------|
| a | paid orders exist | `GET /orders?status=PAID&page=0&size=20` | 200, page whose `content` are orders with status `PAID` |
| b | a PAID order exists | `GET /orders/{orderId}` (id injected by the provider state) | 200, order with status `PAID` |
| c | no order with id 999999 exists | `GET /orders/999999` | 404 `application/problem+json`, type `…/problems/not-found` |
| d | a PAID order exists | `PATCH /orders/{orderId}/status` `{"status":"SHIPPED"}` | 200, order with status `SHIPPED` |
| e | a CREATED order exists | `PATCH /orders/{orderId}/status` `{"status":"SHIPPED"}` | 409 `application/problem+json`, type `…/problems/invalid-status-transition`, `currentStatus` `CREATED` |

```mermaid
flowchart LR
    C["shipping-consumer tests<br/>(OrdersClient, JUnit 5 + Pact)"] -->|HTTP| M["Pact mock server"]
    M --> P["pact file<br/>shipping-consumer/target/pacts<br/>(CI artifact: pacts)"]
    P --> V["orders-api verification<br/>Spring Boot on a random port<br/>Testcontainers Postgres<br/>provider states"]
    V --> K["contract-tests check<br/>on the PR"]
```

```powershell
# Plain build: the consumer tests run and write the pact (fast, no Docker); orders-api skips the verification
.\mvnw.cmd verify

# Consumer tests, then the provider verification only (Docker must be running)
.\mvnw.cmd -Pcontract-tests -pl shipping-consumer,orders-api -am verify

# Verify pacts from another folder
.\mvnw.cmd -Pcontract-tests -pl orders-api -am verify "-Dpact.folder=C:/path/to/pacts"
```

The pact (`shipping-consumer/target/pacts/shipping-service-orders-api.json`) is a build output, not committed.
The verification fails with a clear message if the pact folder is missing or empty, never passes silently.

## CI

GitHub Actions, on `ubuntu-latest` with JDK 25 (Temurin) and the Maven Wrapper:

- **Every PR and push to `main`** ([`ci.yml`](.github/workflows/ci.yml)): three parallel jobs, all required
  checks on `main`. `build` runs `./mvnw verify` (orders-api unit, slice and Testcontainers tests, plus the
  shipping-consumer pact tests); `api-tests` builds `orders-api:local` with BuildKit and runs the full API suite
  in containers mode; `contract-tests` writes the pact and verifies it against orders-api, keeps the pact as the
  artifact `pacts` and lists the verified interactions in the job summary. Test results appear as checks,
  Surefire reports and Allure results are kept as artifacts for 7 days, and the api-tests summary shows the
  random-order seed with the command to replay it. Outdated PR runs are cancelled.
- **Nightly at 06:00 UTC** ([`nightly.yml`](.github/workflows/nightly.yml), also runnable by hand):
  `regression` runs the full suite in containers mode; `compose` runs it against `docker compose up` with
  `BASE_URL` and fails if the row counts of the compose database change. The `regression` results become an
  Allure report with trend history, published to GitHub Pages:
  **https://adderlymh.github.io/restassured-api-portfolio/**
