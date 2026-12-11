# restassured-api-portfolio

API portfolio repo: Spring Boot services plus black-box REST Assured API test suites against them, and
consumer-driven contract tests (Pact) between orders-api and a shipping consumer.
GitHub: `AdderlyMH/restassured-api-portfolio`, default branch `main`.

## Ground rules

- **All work happens in this repository** (`restassured-api-portfolio`). Do not create new folders/repos
  outside it, do not run `git init`, do not change the remote.
- Do not commit or push unless explicitly asked; the owner reviews and commits.
- Always build with the Maven Wrapper (`mvnw.cmd`); there is no `mvn` on PATH.
- Use JDK 25 (`JAVA_HOME`). JDK 21 is also installed on this machine: never use it.

## Stack and versions

| Component            | Version                                            |
|----------------------|----------------------------------------------------|
| Java                 | 25 (Oracle JDK, `maven.compiler.release=25`)       |
| Maven                | 3.9.16 via Maven Wrapper 3.3.4 (`mvnw`, `mvnw.cmd`) |
| Spring Boot          | 4.2.0 (parent of the root pom)                     |
| Spring Framework / Security / Data | 7.x / 7.2 / 4.2 (managed by Boot)    |
| Hibernate ORM        | 7.4 (managed)                                      |
| Jackson              | 3.x (`tools.jackson.*`, managed)                   |
| PostgreSQL           | 18 (`postgres:18` image)                           |
| Flyway               | 12.x (managed)                                     |
| springdoc-openapi    | 3.2.1                                              |
| Testcontainers       | 2.0.x (managed; artifacts `testcontainers-postgresql`, package `org.testcontainers.postgresql`) |
| Runtime image        | `eclipse-temurin:25-jre` (build stage `eclipse-temurin:25-jdk`) |
| REST Assured         | 7.0.0 (`rest-assured-bom` imported in the root pom; `rest-assured.version` overrides Boot's) |
| JUnit                | 6.1.x (managed by Boot)                            |
| Allure               | allure-junit5 / allure-rest-assured 2.35.6; allure-maven 2.18.0 with Allure CLI 2.46.2 (Java, no Node) |
| Pact JVM             | 4.7.7 (`pact.version`): `au.com.dius.pact.consumer:junit5`, `au.com.dius.pact.provider:spring7` (Spring 7 / Boot 4, brings `provider:junit5`), managed in the root pom; spec V4 |
| IDE                  | IntelliJ IDEA 2026.3.1                             |

Spring Boot 4 notes: starters are modular (`spring-boot-starter-webmvc`, `-flyway`, `-webmvc-test`,
`-data-jpa-test`, `-security-test`); test annotations moved, e.g.
`org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`,
`org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`,
`org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase`;
Spring Data's `PropertyReferenceException` is in `org.springframework.data.core`.

## Modules

| Module          | Purpose |
|-----------------|---------|
| `/` (root pom)  | Parent pom (`packaging pom`, Spring Boot parent), dependency management, module list. |
| `test-support`  | Shared test infrastructure: `PostgresTestcontainersConfiguration` (PostgreSQL 18 container wired via `@ServiceConnection`) and `TestUsers` (seeded credentials). Used as a test dependency. |
| `shipping-consumer` | Pact consumer "shipping-service": plain Java client of orders-api (`java.net.http.HttpClient` + Jackson 3, package `org.example.shipping`). **No Spring, no test-support.** In the default reactor and **must stay listed before `orders-api`** in the root pom: its tests write the pact orders-api verifies in the same build (orders-api does not depend on it, so declaration order is the only thing that orders them; avoid `-T`). |
| `orders-api`    | Spring Boot orders service: customers, products (with stock), orders and order items on PostgreSQL. |
| `api-tests`     | Black-box REST Assured suite against orders-api over HTTP only. **Behind the Maven profile `api-tests`** (not in the default reactor). Test scope only; must not depend on `test-support` or any Spring artifact. |

### api-tests at a glance

- Layout: `src/test/java/org/example/apitests/` with `support` (infrastructure), `model` (response records),
  `customers`, `products`, `orders`, `persistence` (tests); JSON Schemas (draft 2020-12) in
  `src/test/resources/schemas`.
- Target: `BASE_URL` (system property or env var) points at a running API. Without it, `ApiEnvironmentExtension`
  (via `@ApiTest`) starts `postgres:18` + the local image `orders-api:local` on one Testcontainers network,
  once per run; it fails fast if the image is missing (`docker compose build api`). No `ImageFromDockerfile`:
  the Dockerfile uses BuildKit cache mounts.
- `TestConfig` also exposes `jdbcUrl()`, `dbUsername()`, `dbPassword()` (container values, or `DB_URL`/
  `DB_USERNAME`/`DB_PASSWORD` defaulting to `jdbc:postgresql://localhost:5433/orders`, `orders`/`orders`).
- `Specs`: `asAdmin()`, `asAlice()`, `anonymous()`, `success(status)`, `problem(...)`, `unauthorized/forbidden/
  notFound/validationError(instance)`. JSON numbers are `BigDecimal`; records are mapped with Jackson 3 and
  fail on unknown properties.
- Data rules: tests create their own customers/products via `TestData` (unique SKU/email/name); anything
  stock-related uses its own product. Never order seeded products (CB-USB has 3 in stock). `SeedData` looks up
  seeded ids (alice, Bob Jones and his PAID order) through the API. Never assert exact totals on shared lists.
- `Db` (support): plain `java.sql` (`org.postgresql:postgresql`, test scope; no Spring JDBC) for verification,
  SQL seeding and cleanup only; the API is still tested over HTTP. Connects with `TestConfig.jdbcUrl()`/
  `dbUsername()`/`dbPassword()`, one short-lived connection per call (thread-safe), fails fast naming the URL.
  Tables: `customer`, `product`, `orders`, `order_item`. Returns `Db.CustomerRow`/`ProductRow`/`OrderRow`/
  `OrderItemRow` (NUMERIC -> `BigDecimal`, TIMESTAMPTZ -> `Instant`), count helpers, `insertProduct(...)`.
  Every query is an Allure step with its result attached.
- Data strategy: unique data plus a watermark cleanup, never TRUNCATE (BASE_URL mode shares the compose
  database and its V2 seed). `TestRun` (root store of `ApiEnvironmentExtension`) has `DbGuard` record max(id)/
  count(*) of the 4 tables and a snapshot of the seeded products (price, stock) and the orders of alice/bob at
  startup; after the last test it deletes rows above the watermark (orders -> product -> customer; order_item
  cascades), checks counts and snapshot, stops the containers, then throws: Surefire reports that as a
  "JUnit Jupiter" failure and `verify` fails. BASE_URL mode assumes nobody else writes to that database
  during the run. SQL-seeded rows sit above the watermark and are removed the same way.
- `DB_CHECKS` (system property or env var, default `true`): `false` skips baseline, cleanup and final check;
  combine with `-DexcludedGroups=db` (every DB-backed test is tagged `db`) so no JDBC connection is opened.
- Persistence tests: compare DB timestamps (microseconds) with a GET response, not the POST response
  (nanoseconds). Assert counts only for rows tied to ids/SKUs/emails the test created.
- Classes run in parallel (`junit-platform.properties`), methods within a class sequentially; class and method
  order are random. The seed is printed as `[junit] CONFIG: ClassOrderer.Random default seed: N` (via
  `src/test/resources/logging.properties`); replay with `"-Djunit.jupiter.execution.order.random.seed=N"`.
  Every test is tagged `smoke` or `regression` (plus `db` if it touches the database).
- Spring-built 400s (type mismatch such as `?status=LOST`, unreadable body) have no `type`/`instance`; use
  `Specs.problem(400)` for those.

### orders-api at a glance

- Endpoints: `/customers` (POST, GET list, GET `/{id}`, GET `/me`), `/products` (POST, GET list, GET `/{id}`),
  `/orders` (POST, GET list with `status` filter + `page`/`size`/`sort`, GET `/{id}`, POST `/{id}/cancel`,
  PATCH `/{id}/status`).
- Order lifecycle: `CREATED -> PAID -> SHIPPED`, `CREATED|PAID -> CANCELLED`. Creating an order locks the
  product rows and decrements stock in one transaction (409 `insufficient-stock` if short); cancelling restores stock.
- Errors: RFC 9457 problem details (`application/problem+json`) from `GlobalExceptionHandler`, including 401/403.
- Security: HTTP Basic, stateless. `admin`/`admin123` (ADMIN), `alice`/`alice123` (CUSTOMER, linked to
  customer row `username='alice'`). Customers only see their own orders (others' orders return 404);
  only ADMIN can create customers/products and PATCH order status.
- DB schema: Flyway `V1__schema.sql`, seed data `V2__seed.sql`; Hibernate `ddl-auto=validate`.
- Docs: Swagger UI `http://localhost:8080/swagger-ui.html`, OpenAPI `http://localhost:8080/v3/api-docs`.
  Health: `http://localhost:8080/actuator/health`.
- Manual requests: `docs/orders.http` (IntelliJ HTTP Client, environment `local` in `docs/http-client.env.json`).

### Contract tests (Pact) at a glance

- Consumer `shipping-service` (`shipping-consumer`), provider `orders-api`, spec V4, tag `pact`. `OrdersClient`:
  `paidOrders(page, size)`, `order(id)`, `markShipped(id)`; 404 -> `OrderNotFoundException`, 409 ->
  `ShippingConflictException` with `currentStatus`. Records are a tolerant reader (unknown properties ignored,
  unlike api-tests) and model only what shipping uses, so the pact pins only that.
- `OrdersClientPactTest` (one class, so `pact.writer.overwrite=true` is safe) has 5 interactions: PAID page,
  GET a PAID order, 404 for 999999, PATCH PAID -> SHIPPED (200), PATCH CREATED -> SHIPPED (409). Matchers only
  (type/regex/eachLike; `numberType` for `total`); exact values only for status codes, status enum values and
  problem type URIs. Paths with an id use `pathFromProviderState("/orders/${orderId}...", "/orders/1001...")`.
- **Auth placeholder rule:** never put real credentials in a pact. `Authorization` is matched by regex
  `Basic .+` with the example `Basic c2hpcHBpbmc6cGxhY2Vob2xkZXI=` (`shipping:placeholder`); the provider test's
  `@TestTemplate` replaces the header of every request with the admin credentials from `TestUsers`.
- The pact is written to `shipping-consumer/target/pacts/shipping-service-orders-api.json` (build output, not
  committed).
- `orders-api/src/test/java/org/example/orders/contract/OrdersApiPactVerificationTest`: `@Provider("orders-api")`,
  `@PactFolder("${pact.folder}")` (Pact resolves the system property; Surefire sets it to
  `${project.basedir}/../shipping-consumer/target/pacts`, override with `-Dpact.folder=...`),
  `@SpringBootTest(RANDOM_PORT)` + `PostgresTestcontainersConfiguration` (Docker required), `HttpTestTarget`
  (real filter chain and `GlobalExceptionHandler`, no MockMvc), `PactVerificationSpring7Provider`. A `@BeforeAll`
  fails fast with a clear message if the folder is unset, missing or has no `*.json`.
- Provider states (through the services/repositories, seeded rows never modified): `paid orders exist` (asserts
  >= 1 PAID order: the V2 seed's Bob Jones order), `a PAID order exists` / `a CREATED order exists` (fresh
  customer, product `PACT-<hex>` with stock 10 and order per state, returns `orderId`), `no order with id 999999
  exists` (asserts absence).
- Tag filtering: root properties `orders-api.test.groups` (empty) / `orders-api.test.excludedGroups` (`pact`) feed
  orders-api's Surefire `groups`/`excludedGroups`; the profile `contract-tests` flips them. So a plain `verify`
  runs the consumer tests (no Docker) and skips the verification, and `-Dgroups=` on the CLI does not reach
  orders-api.
- **`groovy.version` is pinned to 4.0.33 in `orders-api/pom.xml`:** Pact 4.7.7 is built against Groovy 4.0.33,
  Boot 4.2 manages 5.1.3. Groovy only reaches orders-api's test classpath (via `au.com.dius.pact:provider`);
  shipping-consumer gets no Groovy, so it needs no pin. Pact's Kotlin 2.3 / JUnit 5.14 / Spring 7.0 are replaced
  by Boot's Kotlin 2.4, JUnit 6.1 and Spring 7.1 and work (JUnit prints a `CloseableResource` deprecation warning).

## CI (GitHub Actions, `.github/workflows/`)

- `ci.yml` (workflow `CI`; pull_request, push to main, workflow_dispatch): jobs `build` (`./mvnw -B -ntp verify`)
  and `api-tests` (BuildKit image `orders-api:local` via docker/build-push-action with `type=gha` cache, then
  `./mvnw -B -ntp -Papi-tests -pl api-tests -am verify`, containers mode). They run in parallel; **the job ids
  `build` and `api-tests` are the required checks on main: do not rename them.** The junit checks are named
  `build test results` / `api-tests results` so they never collide with those. Artifacts (Surefire, Allure
  results) are kept 7 days; the api-tests summary prints the random-order seed and replay command.
- Third job `contract-tests` in `ci.yml`, parallel to the others (same setup as `build`, timeout 20,
  `cache-dependency-path` root + shipping-consumer + orders-api poms): `./mvnw -B -ntp -Pcontract-tests -pl
  shipping-consumer,orders-api -am verify`. Uploads the pact as artifact `pacts` and the Surefire reports (7 days),
  publishes the junit check `contract-tests results`, and lists the interactions (description, provider states,
  request, status) in the job summary via jq. The job id `contract-tests` becomes a required check on main once it
  has run: do not rename it. No Pact Broker yet; a comment in the job describes publishing to PactFlow
  (`PACT_BROKER_BASE_URL`, `PACT_BROKER_TOKEN`) and `can-i-deploy`. `nightly.yml` does not run contract tests.
- `nightly.yml` (workflow `Nightly`; cron `0 6 * * *` UTC, workflow_dispatch; both only run from main): jobs
  `regression` (containers mode, continues past failures, fails at the end), `compose` (compose stack +
  `-DBASE_URL=http://localhost:8080`, row counts before/after must match), `report` (Allure report with trend
  history restored from the published site, `executor.json` links the run) and `deploy` (GitHub Pages via
  actions/deploy-pages, no gh-pages branch). Report: https://adderlymh.github.io/restassured-api-portfolio/
- Every CI run keeps `DB_CHECKS` on. Workflows use `shell: bash` (pipefail) and `./mvnw -B -ntp`; actions are
  pinned by major tag. Lint locally: `docker run --rm -v "${PWD}:/repo" -w /repo rhysd/actionlint:latest`.
- **`mvnw` must stay mode 100755 in git and LF** (`.gitattributes`); after recreating it on Windows run
  `git update-index --chmod=+x mvnw` and check `git ls-files -s mvnw`. Workflow files stay LF.

## Commands (Windows, run from the repo root)

PowerShell or cmd:

```powershell
# Build + all tests (unit, @WebMvcTest slices, Testcontainers repository test, shipping-consumer pact tests;
# Docker must be running; the Pact provider verification is excluded)
.\mvnw.cmd verify

# Tests only / a single test class
.\mvnw.cmd test
.\mvnw.cmd -pl orders-api -am test "-Dtest=OrderServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false"

# Package without tests
.\mvnw.cmd -DskipTests package

# Run everything in Docker (API on :8080, Postgres on host port 5433)
docker compose up -d --build
docker compose ps
curl.exe http://localhost:8080/actuator/health
docker compose logs -f api
docker compose down          # add -v to also drop the database volume

# Run the API from the host against the compose Postgres
docker compose up -d postgres
.\mvnw.cmd -pl orders-api -am spring-boot:run

# API tests (profile api-tests). Containers mode: needs Docker and the image from "docker compose build api"
docker compose build api
.\mvnw.cmd -Papi-tests -pl api-tests -am verify
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dgroups=smoke"
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-Dtest=OrdersApiTest" "-Dsurefire.failIfNoSpecifiedTests=false"
# Against a running stack (docker compose up -d)
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080"
# Without any database access (e.g. a remote API): skip db tests and the cleanup/final check
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=https://..." "-DexcludedGroups=db" "-DDB_CHECKS=false"
# Allure report from the last run (target/allure-results is cleared at the start of each run)
.\mvnw.cmd -Papi-tests -pl api-tests allure:serve
.\mvnw.cmd -Papi-tests -pl api-tests allure:report   # -> api-tests/target/site/allure-maven-plugin/index.html

# Contract tests: consumer pact tests (no Docker; also part of plain "verify"), then the provider verification (Docker)
.\mvnw.cmd -pl shipping-consumer test
.\mvnw.cmd -Pcontract-tests -pl shipping-consumer,orders-api -am verify
.\mvnw.cmd -Pcontract-tests -pl orders-api -am verify "-Dpact.folder=C:/path/to/pacts"
```

The Dockerfile copies every module's `pom.xml` (including `shipping-consumer` and `api-tests`, which the image
does not build) before building; every module the root pom lists must exist in the build stage, so keep that
list in sync when adding modules.

Postgres is published on host port **5433** because a local PostgreSQL 18 service occupies 5432 on this
machine. Override the datasource with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
