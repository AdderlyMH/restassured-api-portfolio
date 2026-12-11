# restassured-api-portfolio

API portfolio repo: Spring Boot services plus black-box REST Assured API test suites against them.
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

## CI (GitHub Actions, `.github/workflows/`)

- `ci.yml` (workflow `CI`; pull_request, push to main, workflow_dispatch): jobs `build` (`./mvnw -B -ntp verify`)
  and `api-tests` (BuildKit image `orders-api:local` via docker/build-push-action with `type=gha` cache, then
  `./mvnw -B -ntp -Papi-tests -pl api-tests -am verify`, containers mode). They run in parallel; **the job ids
  `build` and `api-tests` are the required checks on main: do not rename them.** The junit checks are named
  `build test results` / `api-tests results` so they never collide with those. Artifacts (Surefire, Allure
  results) are kept 7 days; the api-tests summary prints the random-order seed and replay command.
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
# Build + all tests (unit, @WebMvcTest slices, Testcontainers repository test; Docker must be running)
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
```

The Dockerfile copies every module's `pom.xml` (including `api-tests`) before building; keep that list in
sync when adding modules.

Postgres is published on host port **5433** because a local PostgreSQL 18 service occupies 5432 on this
machine. Override the datasource with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
