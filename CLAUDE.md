# restassured-api-portfolio

API portfolio repo: Spring Boot services plus black-box REST Assured API test suites against them, and
consumer-driven contract tests (Pact) between orders-api and a shipping consumer, and k6 performance tests.
GitHub: `AdderlyMH/restassured-api-portfolio`, default branch `main`.
README.md is the beginner-friendly front door (what it proves, measured results, step-by-step guide); the technical
details live in `docs/` (`architecture.md`, `testing-guide.md`, `contract-tests.md`, `performance-tests.md`,
`ci-and-nightly.md`, `dependency-and-security-policy.md`).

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
| Maven                | 3.10.3 via Maven Wrapper 3.3.4 (`mvnw`, `mvnw.cmd`) |
| Spring Boot          | 4.2.0 (parent of the root pom)                     |
| Spring Framework / Security / Data | 7.x / 7.2 / 4.2 (managed by Boot)    |
| Hibernate ORM        | 7.4 (managed)                                      |
| Jackson              | 3.x (`tools.jackson.*`, managed)                   |
| PostgreSQL           | 18, one exact tag everywhere: `postgres:18.7` (docker-compose.yml, `PostgresTestcontainersConfiguration`, api-tests `ApiEnvironment`; `PostgresImageConsistencyTest` enforces it). Majors only by hand |
| Flyway               | 12.x (managed)                                     |
| springdoc-openapi    | 3.2.1                                              |
| Testcontainers       | 2.0.x (managed; artifacts `testcontainers-postgresql`, package `org.testcontainers.postgresql`) |
| Runtime image        | `eclipse-temurin:25.0.5.1_2-jre` + `apt-get upgrade` (build stage `eclipse-temurin:25.0.5.1_2-jdk`); exact tags so Dependabot bumps them |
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

## Dependencies and security

- **Override rule:** fix a flagged dependency with a newer Boot 4.2.x parent if one has the fix; otherwise override
  the Boot property in the root pom (`postgresql.version`, `tomcat.version`, ...) or, for a library Boot does not
  manage, pin it in the root `dependencyManagement` through a property. Every override carries a comment with the
  advisory id(s) and the scan date, and is removed once Boot (or the dependency that brings it) catches up. List
  each override in `docs/dependency-and-security-policy.md` (section "Overrides"). Current overrides: `guava.version`
  (GHSA-xxph-c9ww-hj94) and `bouncycastle.version` (4 GHSAs), both only on the test classpath through Pact.
  Never take Flyway 13.x, allure-maven 3.x or a Spring Boot major without the owner.
- **`groovy.version` 4.0.33 in orders-api stays** (Pact 4.7.7 needs Groovy 4; Boot manages 5.x); it is not a
  security override. k6 stays at 2.4.0.
- Scanners (commands in `docs/dependency-and-security-policy.md`): OSV-Scanner on the source and on a CycloneDX SBOM of all modules (the source
  scan cannot resolve orders-api because of the local test-support SNAPSHOT; the SBOM scan is the complete one),
  Trivy on `orders-api:local` and `postgres:18.7`. Findings without a fix are listed in `docs/dependency-and-security-policy.md`, never silenced.
- Dependabot (`.github/dependabot.yml`): Maven (all module directories), github-actions, docker, docker-compose;
  weekly Monday America/Lima, minor+patch grouped per ecosystem. PostgreSQL majors are never taken from Dependabot (ignore rule in the docker and docker-compose entries): a major is a planned, by-hand upgrade of compose, both Testcontainers constants and the docs together. **A Dependabot PR is merged only when `build`,
  `api-tests`, `contract-tests` and `perf-smoke` pass.**

## Modules

| Module          | Purpose |
|-----------------|---------|
| `/` (root pom)  | Parent pom (`packaging pom`, Spring Boot parent), dependency management, module list. |
| `test-support`  | Shared test infrastructure: `PostgresTestcontainersConfiguration` (`postgres:18.7` container wired via `@ServiceConnection`) and `TestUsers` (seeded credentials). Used as a test dependency. Its `PostgresImageConsistencyTest` (runs in plain `verify`) fails when docker-compose.yml, `PostgresTestcontainersConfiguration.POSTGRES_IMAGE` and api-tests' `ApiEnvironment.POSTGRES_IMAGE` differ or the compose tag is not exact. |
| `shipping-consumer` | Pact consumer "shipping-service": plain Java client of orders-api (`java.net.http.HttpClient` + Jackson 3, package `org.example.shipping`). **No Spring, no test-support.** In the default reactor and **must stay listed before `orders-api`** in the root pom: its tests write the pact orders-api verifies in the same build (orders-api does not depend on it, so declaration order is the only thing that orders them; avoid `-T`). |
| `orders-api`    | Spring Boot orders service: customers, products (with stock), orders and order items on PostgreSQL. |
| `api-tests`     | Black-box REST Assured suite against orders-api over HTTP only. **Behind the Maven profile `api-tests`** (not in the default reactor). Test scope only; must not depend on `test-support` or any Spring artifact (so `ApiEnvironment.POSTGRES_IMAGE` is its own constant, `postgres:18.7`, checked by test-support's `PostgresImageConsistencyTest`). |
| `perf-tests/`   | k6 performance tests (plain JavaScript, **not a Maven module**, not in the root pom or the Dockerfile). k6 2.4.0 (local install from the .msi, on PATH). |

### api-tests at a glance

- Layout: `src/test/java/org/example/apitests/` with `support` (infrastructure), `model` (response records),
  `customers`, `products`, `orders`, `persistence` (tests); JSON Schemas (draft 2020-12) in
  `src/test/resources/schemas`.
- Target: `BASE_URL` (system property or env var) points at a running API. Without it, `ApiEnvironmentExtension`
  (via `@ApiTest`) starts `postgres:18.7` + the local image `orders-api:local` on one Testcontainers network,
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
- Data strategy (reader-facing version: `docs/testing-guide.md#data-strategy`): unique data plus a watermark cleanup, never TRUNCATE (BASE_URL mode shares the compose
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

### Performance tests (k6) at a glance

- Layout: `perf-tests/lib/config.js` (env vars, `thresholds()`, `STEPS`), `lib/http.js` (`getAs`/`postAs(user, path,
  body, name)`: Basic auth, every request has a `name` tag), `lib/checks.js`, `lib/flow.js` (`createProducts`,
  `warmUp`, `orderFlow`), `lib/summary.js` (own text summary + JSON; **no remote imports, nothing from jslib.k6.io,
  no vendored code**), `data/order-profiles.json` (SharedArray: 1–3 lines, quantity 1–5), `scenarios/smoke.js`,
  `load.js`, `stress.js` (manual only), `ci/job-summary.sh` (Markdown job summary from the JSON, with jq).
- Flow (one iteration = 3 requests, each in its own `group()`, as alice): `GET /products?size=20` (name
  `GET /products`), `POST /orders` with distinct random products from setup (`POST /orders`), `GET /orders/{id}`
  (`GET /orders/{id}`). Checks status, Location, id, status CREATED, total > 0, items length.
- `setup()` as admin creates 20 products `K6-<run id>-<n>` (price 9.99–99.99, stock 1000000) and warms up; it
  throws with status and body on any unexpected status (k6 exits 107). Product ids come from setup (a SharedArray
  is built in the init context and cannot hold them).
- **Data-pollution rule:** perf runs write orders and products that cannot be deleted (no DELETE endpoint). Never
  order seeded products. Never run k6 against the stack api-tests uses in BASE_URL mode, nor at the same time as
  the nightly row-count check. In CI every k6 run gets its own compose stack in its own job, removed with
  `docker compose down -v`; locally run `docker compose down -v` afterwards.
- Env vars (`-e NAME=value` or environment): `BASE_URL` (`http://localhost:8080`), `ADMIN_USER`/`ADMIN_PASSWORD`,
  `ALICE_USER`/`ALICE_PASSWORD` (local defaults), `P95_MS` (500), `ERROR_RATE` (0.01), `LOAD_PEAK` (load.js peak in
  it/s, integer >= 2, script default 8 = 24 req/s; `nightly.yml` sets `LOAD_PEAK: "5"` (15 req/s) on the k6 step),
  `RESULTS_DIR`
  (`perf-tests/results`). Ask the owner before changing the defaults. HTML report: `K6_WEB_DASHBOARD=true`,
  `K6_WEB_DASHBOARD_EXPORT=perf-tests/results/<scenario>.html` (`K6_WEB_DASHBOARD_PORT=-1` in CI); k6 skips the
  export for short runs, so nothing may depend on the HTML: the JSON summary is the reliable artifact.
- Thresholds: `http_req_failed rate<ERROR_RATE` (abortOnFail), `http_req_duration p(95)<P95_MS` overall and per
  step (`{name:...}`), `checks rate>0.99`; load and stress add `dropped_iterations count==0`. A breach exits 99.
- Scenarios: smoke `constant-vus` 2 VUs 1 min (sleep 1); load `ramping-arrival-rate` 2→`LOAD_PEAK`/2 it/s (1m),
  hold `LOAD_PEAK`/2 (3m), →`LOAD_PEAK` (2m), →0 (30s), preAllocatedVUs 50 / maxVUs 300; stress (manual) 2-minute
  steps at 5, 10, 15, 20, 30, 40, 50, 60 it/s (about 17 minutes if it never aborts; all 300 VUs preallocated), requests tagged `rate:<n>` (transitions `rate:ramp`) with a per-step p95
  threshold (abortOnFail): the first ✗ step is the ceiling.
- **Capacity note:** every authenticated request costs about 65 ms of BCrypt CPU (HTTP Basic is verified on every
  stateless request; `/actuator/health` without auth answers in about 5 ms), which caps the API at roughly 60–120 req/s
  (stress.js, k6 on the same machine: the recorded run broke at the 20 it/s step, an earlier one held 40 it/s) on
  the owner's 6C/12T machine and lower on GitHub runners. Load profiles must stay below that: the nightly sets `LOAD_PEAK: "5"`
  in `nightly.yml` (4 vCPUs shared by API, Postgres and k6; a conservative start) while the script default stays 8;
  tune it in `nightly.yml`, not the default: raise it once runner numbers exist, lower it if the runner drops iterations. A cheaper password check (cache or lower
  BCrypt cost) would be a separate orders-api change.
- `handleSummary` writes `perf-tests/results/<scenario>-summary.json` (`JSON.stringify(data)`) and prints the text
  summary; `perf-tests/results/` is git-ignored. Run k6 from the repo root (paths are relative to it).
- k6 2.x reports unhandled promise rejections as script errors: the scripts use synchronous `k6/http` only.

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
- Fourth job `perf-smoke` in `ci.yml`, parallel to the others (timeout 15, `contents: read`): builds `orders-api:local`
  (same `type=gha` cache), `docker compose up -d --wait --wait-timeout 180 --no-build`, `grafana/setup-k6-action@v1`
  (k6 2.4.0), then `k6 run perf-tests/scenarios/smoke.js` directly (exit code 99 fails the job). Uploads
  `perf-tests/results` as `k6-smoke` (7 days), writes the job summary with `perf-tests/ci/job-summary.sh`,
  `docker compose logs api` on failure, `docker compose down -v` always. **`perf-smoke` is not a required check**
  (the owner decides after it has run green); do not rename it. A CI-only `P95_MS` is set only if the owner decides.
- `nightly.yml` job `perf` (parallel to `regression` and `compose`, own runner and stack, timeout 25): `load.js`
  (`LOAD_PEAK: "5"` set on the step; script default 8) with `continue-on-error`, artifact `k6-load`, job summary, fails at the end if k6 failed. `report` needs
  `[regression, perf]`, downloads `k6-load` (`continue-on-error`) and, after the Allure report and before
  `upload-pages-artifact`, copies `load.html` to `api-tests/target/site/allure-maven-plugin/perf/index.html` plus
  `load-summary.json` (a missing HTML or artifact writes a notice, never fails). k6 report:
  https://adderlymh.github.io/restassured-api-portfolio/perf/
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

# k6 performance tests (from the repo root, against a throwaway compose stack; data cannot be deleted)
docker compose up -d --build
k6 run perf-tests\scenarios\smoke.js
k6 run -e P95_MS=1 perf-tests\scenarios\smoke.js      # forced threshold breach: exit code 99
k6 run perf-tests\scenarios\load.js                   # about 6.5 minutes, peak LOAD_PEAK (script default 8 it/s; nightly uses 5)
k6 run -e LOAD_PEAK=12 perf-tests\scenarios\load.js
k6 run perf-tests\scenarios\stress.js                 # manual only, up to ~17 min, aborts at the first step over P95_MS
# HTML report (k6 web dashboard export)
New-Item -ItemType Directory -Force perf-tests\results
$env:K6_WEB_DASHBOARD='true'; $env:K6_WEB_DASHBOARD_EXPORT='perf-tests/results/smoke.html'; k6 run perf-tests\scenarios\smoke.js
docker compose down -v
```

The Dockerfile copies every module's `pom.xml` (including `shipping-consumer` and `api-tests`, which the image
does not build) before building; every module the root pom lists must exist in the build stage, so keep that
list in sync when adding modules.

Postgres is published on host port **5433** because a local PostgreSQL 18 service occupies 5432 on this
machine. Override the datasource with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
