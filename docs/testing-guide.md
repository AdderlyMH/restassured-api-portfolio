# Testing guide

The functional tests: orders-api's own tests, and the black-box API suite in `api-tests`.

## Contents

- [Test layers and counts](#test-layers-and-counts)
- [What the api-tests cover](#what-the-api-tests-cover)
- [Running the api-tests](#running-the-api-tests)
- [Tags](#tags)
- [Configuration](#configuration)
- [How the suite stays reliable](#how-the-suite-stays-reliable)
- [Data strategy](#data-strategy)
- [Random order and replay](#random-order-and-replay)
- [Layout](#layout)
- [Allure report](#allure-report)

## Test layers and counts

Counted from the Surefire XML reports of a local run on 2026-12-12; the CI checks on `main` the same day show
the same totals.

| Layer | Where | Tests | Runs in |
|-------|-------|-------|---------|
| Unit, `@WebMvcTest` slices, Testcontainers repository test | `orders-api` | 73 | `.\mvnw.cmd verify` (CI job `build`) |
| PostgreSQL tag consistency | `test-support` | 1 | `.\mvnw.cmd verify` |
| Pact consumer tests | `shipping-consumer` | 5 | `.\mvnw.cmd verify` and `contract-tests` |
| Pact provider verification | `orders-api` (tag `pact`) | 5 | profile `contract-tests` only |
| Black-box API tests | `api-tests` | 98 | profile `api-tests` (CI job `api-tests`, nightly) |

## What the api-tests cover

Black-box tests for all 12 endpoints: happy paths, Bean Validation errors (400 with field errors),
401/403/404 (including 404 rather than 403 for another customer's order), 409 insufficient stock and invalid
status transitions, the CREATED -> PAID -> SHIPPED / CANCELLED lifecycle with stock restoration, paging,
sorting and filtering, and JSON Schema contracts. Responses are deserialised into Java records for
field-level AssertJ checks; money is compared exactly as `BigDecimal`. Persistence tests (tag `db`) pair API
calls with plain-JDBC SQL assertions: rows, totals, stock, versions, rollback on 409, no rows on 400,
concurrent orders never overselling (8 orders at once for a product with stock 3: exactly 3 succeed), and
SQL-seeded rows read back through the API.

## Running the api-tests

```powershell
# 1) Containers mode: the suite starts postgres:18.7 + orders-api:local itself (Docker only)
docker compose build api
.\mvnw.cmd -Papi-tests -pl api-tests -am verify

# 2) Against an already running API
docker compose up -d
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080"

# Only the smoke tests (tags: smoke, regression, db)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dgroups=smoke"

# One class
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dtest=OrdersApiTest" "-Dsurefire.failIfNoSpecifiedTests=false"

# Without the database checks (API only, e.g. when the database is not reachable)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080" "-DexcludedGroups=db" "-DDB_CHECKS=false"
```

In containers mode the suite starts PostgreSQL and the local image `orders-api:local` on one Testcontainers
network, once per run. It fails fast if the image is missing; build it with `docker compose build api`.

orders-api's own tests:

```powershell
.\mvnw.cmd verify
.\mvnw.cmd test
.\mvnw.cmd -pl orders-api -am test "-Dtest=OrderServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

## Tags

Every test is tagged `smoke` or `regression`, plus `db` if it touches the database. Filter with
`-Dgroups=...` or `-DexcludedGroups=...`.

## Configuration

`BASE_URL` can be a system property or an environment variable. For direct database checks, `TestConfig`
exposes the JDBC URL and credentials: the test container's, or `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`
(default `jdbc:postgresql://localhost:5433/orders`, `orders`/`orders`) when `BASE_URL` is set.

`DB_CHECKS` (system property or environment variable, default `true`): `false` skips the baseline, the cleanup
and the final check. Combine it with `-DexcludedGroups=db` so no JDBC connection is opened at all.

## How the suite stays reliable

The suite runs in parallel and repeatedly against the same database:

- Every test creates its own customers and products through the API (unique SKUs, names, emails); anything
  that depends on stock uses its own product with a known stock. Seeded products are never ordered from.
- Seeded ids (alice, Bob Jones and his PAID order) are looked up through the API, not hard-coded.
- Shared lists are never asserted by exact totals, only by the ids a test created and by the page envelope's
  internal consistency.
- Persistence tests compare database timestamps (microseconds) with a GET response, not with the POST response
  (nanoseconds).

## Data strategy

The database is left as found, without TRUNCATE:

- At startup the suite records max(id) and count(*) of every table plus the seeded products and orders.
- After the last test it deletes every row above that watermark (orders, products, customers) and fails the
  build if counts or seeded rows differ. `BASE_URL` mode assumes nobody else writes to the database meanwhile.
- `-DDB_CHECKS=false` turns this off; add `-DexcludedGroups=db` to skip the SQL-backed tests as well.

Measured on 2026-12-12 in `BASE_URL` mode against a fresh compose stack: row counts before and after the run
were identical (customer 2, product 5, orders 2, order_item 3). The nightly `compose` job checks the same thing
on every run.

## Random order and replay

Test classes run in parallel; methods within a class run one after another. Class and method order are random.
The seed is printed at startup as `[junit] CONFIG: ClassOrderer.Random default seed: N`; replay that order with:

```powershell
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Djunit.jupiter.execution.order.random.seed=N"
```

The CI and nightly job summaries print the seed and this command.

## Layout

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

## Allure report

Allure turns the test results into an HTML report: every test with its HTTP requests and responses, and every
SQL query as a step with its result attached. `target/allure-results` is cleared at the start of each run, so
the report always shows the last run.

```powershell
# Builds the report and opens it in your browser (downloads the Allure 2 command line; no Node.js). Ctrl+C stops it.
.\mvnw.cmd -Papi-tests -pl api-tests allure:serve
# Or write it to api-tests/target/site/allure-maven-plugin/index.html
.\mvnw.cmd -Papi-tests -pl api-tests allure:report
```

The nightly report with trend history: https://adderlymh.github.io/restassured-api-portfolio/
