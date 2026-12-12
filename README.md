# restassured-api-portfolio

[![CI](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml)
[![Nightly](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml)
[![Allure report](https://img.shields.io/badge/Allure-report-orange)](https://adderlymh.github.io/restassured-api-portfolio/)
[![k6 report](https://img.shields.io/badge/k6-report-7d64ff)](https://adderlymh.github.io/restassured-api-portfolio/perf/)

A Spring Boot orders service, a black-box REST Assured test suite that exercises it purely over HTTP, and
consumer-driven contract tests (Pact) between it and a shipping consumer.

| Module              | What it is |
|---------------------|------------|
| `orders-api`        | Spring Boot 4 / Java 25 service: customers, products with stock, orders with a status lifecycle, on PostgreSQL 18. HTTP Basic security, RFC 9457 problem details. |
| `test-support`      | Spring test infrastructure (Testcontainers `@ServiceConnection`) used by orders-api's own tests. |
| `shipping-consumer` | Plain Java client of orders-api (no Spring) for a shipping service; its Pact tests record the contract orders-api must keep. |
| `api-tests`         | REST Assured 7 + JUnit 6 + Allure suite against the running API (Maven profile `api-tests`). |
| `perf-tests/`       | k6 performance tests (plain JavaScript, not a Maven module): smoke on every PR, load nightly. |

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
# 1) Containers mode: the suite starts postgres:18.7 + orders-api:local itself (Docker only)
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

## Performance tests

[k6](https://grafana.com/docs/k6/) 2.4 scripts in `perf-tests/` (plain JavaScript, not a Maven module) with
pass/fail thresholds: a smoke on every PR and a load run every night.

- **Flow** (one iteration, as alice, 3 requests, each in its own `group()` and with its own `name` tag so thresholds
  and the report are per step): list products (`GET /products?size=20`), create an order of 1–3 lines with
  quantity 1–5 (profiles in `perf-tests/data/order-profiles.json`, a `SharedArray`), read it back
  (`GET /orders/{id}`). Checks: status codes, `Location`, `id`, status `CREATED`, `total` > 0, items length.
- **smoke**: 2 VUs for 1 minute, 1 s think time. **load**: open model in iterations per second
  (`ramping-arrival-rate`) 2 → `LOAD_PEAK`/2 in 1 min, `LOAD_PEAK`/2 for 3 min, → `LOAD_PEAK` in 2 min, → 0 in
  30 s; `LOAD_PEAK` defaults to 8 it/s (24 requests/s) in the script, and the nightly job sets it to 5 it/s
  (15 requests/s) in `nightly.yml`. **stress** (manual only): 2-minute steps at 5, 10, 15, 20,
  30, 40, 50 and 60 it/s (about 17 minutes if it never aborts) with p95 measured per step; it aborts at the first
  step whose p95 crosses `P95_MS`, which is the machine's ceiling.
- **Thresholds**: failure rate < `ERROR_RATE` (default 0.01, aborts the run early), p95 < `P95_MS` (default 500 ms)
  overall and per step, checks > 99 %; load and stress also require `dropped_iterations == 0`, so a saturated
  system fails visibly instead of quietly sending less load. A breach makes k6 exit with code 99.
- **Why `setup()` creates its own products**: `POST /orders` decrements stock under a row lock and there is no
  DELETE endpoint, while the seeded products have little stock (CB-USB has 3). Ordering them would break the
  api-tests and, soon, the perf run itself (409 insufficient-stock). So `setup()`, as admin, creates 20 products
  `K6-<run id>-<n>` with stock 1,000,000, warms the API up and hands their ids to the VUs; it throws (status and
  body in the message) if anything is off, so a broken setup can never look like a pass.
- **Data**: perf runs leave orders and products behind. Never point k6 at a database something else relies on
  (e.g. the stack the api-tests use with `BASE_URL`); in CI each run gets its own compose stack, removed with
  `docker compose down -v`. Locally, do the same afterwards.

```powershell
docker compose up -d --build
k6 run perf-tests\scenarios\smoke.js
k6 run -e P95_MS=1 perf-tests\scenarios\smoke.js     # impossible threshold: k6 exits with code 99
k6 run perf-tests\scenarios\load.js                  # about 6.5 minutes, peak LOAD_PEAK=8 it/s (script default)
k6 run -e LOAD_PEAK=12 perf-tests\scenarios\load.js  # another peak (iterations per second, integer >= 2)
k6 run perf-tests\scenarios\stress.js                # manual: finds the ceiling, up to about 17 minutes

# HTML report (k6's built-in web dashboard, exported at the end of the run)
New-Item -ItemType Directory -Force perf-tests\results
$env:K6_WEB_DASHBOARD='true'; $env:K6_WEB_DASHBOARD_EXPORT='perf-tests/results/load.html'
k6 run perf-tests\scenarios\load.js

docker compose down -v
```

Environment variables (`-e NAME=value`): `BASE_URL` (default `http://localhost:8080`), `ADMIN_USER`,
`ADMIN_PASSWORD`, `ALICE_USER`, `ALICE_PASSWORD`, `P95_MS`, `ERROR_RATE`, `LOAD_PEAK` (load.js peak in
iterations per second; script default 8, the nightly job sets `LOAD_PEAK: "5"` in `nightly.yml`), `RESULTS_DIR` (default
`perf-tests/results`). Every run writes `perf-tests/results/<scenario>-summary.json` (git-ignored) and prints a
compact per-step summary.

Nightly k6 load report: **https://adderlymh.github.io/restassured-api-portfolio/perf/**

Baseline, measured locally on 2026-12-11 (AMD Ryzen 5 7535HS 6C/12T, 31 GB RAM, Windows 11, Docker Desktop
29.10 with 12 CPUs / 15 GB; k6 on the same machine, compose stack as above, default thresholds):

| Scenario | p50 | p95 | p99 | Requests/s | Failure rate | Result | CI (GitHub runner) |
|----------|-----|-----|-----|------------|--------------|--------|--------------------|
| smoke    | 68.6 ms | 81.6 ms | 117.1 ms | 5.2 | 0.00 % | pass | |
| load (`LOAD_PEAK=8`) | 61.7 ms | 70.3 ms | 80.2 ms | 13.4 (peak 24) | 0.00 % | pass: 0 dropped, at most 50 VUs | |

Measured local ceiling (`k6 run perf-tests\scenarios\stress.js`, same machine, 2026-12-11): the run aborted at
the **20 it/s step (60 req/s)**, where p95 reached 527 ms (p90 156 ms, p99 1.24 s, max 2.08 s). The steps before it
held: p95 76 ms at 5 it/s, 75 ms at 10 and 125 ms at 15. The ceiling varies from run to run on a shared desktop
(an earlier run with steps up to 40 it/s held all of them, p95 119 ms at 40 it/s), so treat 20 it/s ≈ 60 req/s as
the conservative figure; the script's default load peak of 8 it/s (24 req/s) stays well below it, and the nightly
runs at 5 it/s (15 req/s) on a 4-vCPU runner.

**Capacity note.** Every authenticated request costs about 65 ms of BCrypt CPU, because HTTP Basic is verified on
every stateless request: `/actuator/health` without credentials answers in about 5 ms, while any authenticated
request (even one with a wrong password, answered 401) takes about 65 ms. That caps the API at roughly 60–120 req/s on this
6C/12T machine (with k6 sharing it; stress.js broke at 60 req/s in its recorded run), and lower on a 4-vCPU GitHub
runner. Load profiles must stay below that:
`LOAD_PEAK` sets the peak (script default 8). The nightly job sets `LOAD_PEAK: "5"` in `nightly.yml` as a
conservative start for a GitHub runner, whose 4 vCPUs are shared by the API, Postgres and k6; tune it there (not
in the script default): raise it once real runner numbers exist, lower it if the runner drops iterations. A cheaper password check (an authentication cache or a lower BCrypt cost)
would be a separate orders-api change, not part of the performance tests.

## CI

GitHub Actions, on `ubuntu-latest` with JDK 25 (Temurin) and the Maven Wrapper:

- **Every PR and push to `main`** ([`ci.yml`](.github/workflows/ci.yml)): three parallel jobs, all required
  checks on `main`. `build` runs `./mvnw verify` (orders-api unit, slice and Testcontainers tests, plus the
  shipping-consumer pact tests); `api-tests` builds `orders-api:local` with BuildKit and runs the full API suite
  in containers mode; `contract-tests` writes the pact and verifies it against orders-api, keeps the pact as the
  artifact `pacts` and lists the verified interactions in the job summary. Test results appear as checks,
  Surefire reports and Allure results are kept as artifacts for 7 days, and the api-tests summary shows the
  random-order seed with the command to replay it. Outdated PR runs are cancelled. A fourth job, `perf-smoke`
  (not a required check), runs the k6 smoke against its own compose stack; a threshold breach fails it, the
  results are kept as the artifact `k6-smoke` and p50/p95/p99 per step, failure rate and iterations appear in the
  job summary.
- **Nightly at 06:00 UTC** ([`nightly.yml`](.github/workflows/nightly.yml), also runnable by hand):
  `regression` runs the full suite in containers mode; `compose` runs it against `docker compose up` with
  `BASE_URL` and fails if the row counts of the compose database change. The `regression` results become an
  Allure report with trend history, published to GitHub Pages:
  **https://adderlymh.github.io/restassured-api-portfolio/**. In parallel, `perf` runs the k6 load scenario with
  `LOAD_PEAK: "5"` (5 it/s, 15 requests/s) on its own compose stack (artifact `k6-load`); its HTML report is published next to the Allure report at
  **https://adderlymh.github.io/restassured-api-portfolio/perf/** (with `load-summary.json`).

## Dependency and security policy

**Scanning** (from the repo root, Docker running):

```powershell
# Dependencies, from the poms. OSV resolves through Maven Central, so it cannot resolve orders-api (it depends on the
# local test-support SNAPSHOT): treat this as a quick check, the SBOM scan below is the complete one.
docker run --rm -v "${PWD}:/src" ghcr.io/google/osv-scanner:latest scan source -r /src
# Complete dependency scan: Maven writes a CycloneDX SBOM of every module (test scope included), OSV scans it
.\mvnw.cmd -B -q -Papi-tests -DskipTests package org.cyclonedx:cyclonedx-maven-plugin:makeAggregateBom "-DincludeTestScope=true" "-DoutputFormat=json" "-DoutputName=bom" "-DoutputDirectory=target/sbom"
docker run --rm -v "${PWD}/target/sbom:/sbom" ghcr.io/google/osv-scanner:latest scan source -L /sbom/bom.json
# Images
docker compose build api
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock aquasec/trivy:latest image --severity HIGH,CRITICAL orders-api:local
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock aquasec/trivy:latest image --severity HIGH,CRITICAL postgres:18.7
```

**Updates:** [Dependabot](.github/dependabot.yml) opens grouped minor/patch PRs every Monday (America/Lima) for
Maven (all modules), GitHub Actions, the Dockerfile and `docker-compose.yml`; majors come as separate PRs, and
majors of Spring Boot, Flyway and allure-maven are ignored (decided by hand). PostgreSQL majors are never taken from Dependabot: docker-compose.yml and both Testcontainers images (test-support, api-tests) pin the same exact 18.x tag, `PostgresImageConsistencyTest` fails the build if they differ, and a new major is a planned upgrade by hand. Dependabot security updates and alerts
are enabled in the repository settings. A Dependabot PR is merged only when `build`, `api-tests`,
`contract-tests` and `perf-smoke` pass. The base images are pinned to exact tags (`eclipse-temurin:25.0.5.1_2-jdk`/
`-jre`, `postgres:18.7`) so Dependabot can propose new builds; the runtime stage also runs `apt-get upgrade` so
Ubuntu security fixes land before the next Temurin rebuild.

**Overrides** (root `pom.xml`, each with its advisory ids and date in a comment). Neither library is managed by
Spring Boot; both reach only the test classpath (shipping-consumer, orders-api) through Pact 4.7.7 ->
`io.pact.plugin.driver:core` 1.2.4:

| Property | Pins | Advisories (scan of 2026-12-11) | Remove when |
|---|---|---|---|
| `guava.version` 33.8.0-jre | `com.google.guava:guava` (was 33.4.8-jre) | GHSA-xxph-c9ww-hj94 | Pact's plugin driver brings guava >= 33.7.2 |
| `bouncycastle.version` 1.87 | `bcprov`/`bcpkix`/`bcutil-jdk18on` (were 1.81/1.81.1) | GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26, GHSA-p93r-85wp-75v3, GHSA-wg6q-6289-32hp | Pact's plugin driver brings bcprov >= 1.85 and bcpkix >= 1.84 |

To remove one: delete the property and its `dependencyManagement` entries, run
`.\mvnw.cmd dependency:tree "-Dincludes=com.google.guava,org.bouncycastle"`, rescan the SBOM; keep the pin if the
advisory comes back. A future override of a Boot-managed version (e.g. `postgresql.version`, `tomcat.version`)
works the same way: set the property in the root pom with the advisory id and date, and remove it once a Boot 4.2.x
release manages a fixed version. `groovy.version` 4.0.33 in `orders-api/pom.xml` is not a security override: Pact
4.7.7 needs Groovy 4 (Boot manages 5.x); keep it until a Pact release supports Groovy 5.

**Known findings without a fix in this repo** (Trivy, 2026-12-11; `orders-api:local` has none):
`postgres:18.7` (the newest PostgreSQL 18 image, used only for local development, CI and tests, never exposed to the
internet; we do not build it) reports
- 19 HIGH/CRITICAL Debian CVEs with no Debian fix yet (status `affected`/`fix_deferred`), including the CRITICAL
  CVE-2026-6653 in libxml2 (denial of service via crafted XML; PostgreSQL only parses XML if asked to);
- 4 HIGH Debian CVEs fixed in Debian but not yet in the image (CVE-2026-136270 glibc, CVE-2026-107494 and
  CVE-2026-124709 openssl, CVE-2026-124851 zstd): they disappear with the next rebuild of the official image
  (`docker compose pull`, or Dependabot's next `postgres` tag);
- 26 Go standard-library CVEs (1 CRITICAL, CVE-2025-68121) in `/usr/local/bin/gosu`, built with Go 1.24.6 by the
  image maintainers; gosu only drops privileges at container start and does no networking;
- a "secret" `/etc/ssl/private/ssl-cert-snakeoil.key`: the self-signed key of Debian's `ssl-cert` package, generated
  per image build and unused (SSL is off in our setup). Not a leaked credential.

None of these may reach the internet: the AWS phase must use a managed PostgreSQL or an image rebuilt and rescanned
without HIGH/CRITICAL findings.
