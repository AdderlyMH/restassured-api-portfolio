# restassured-api-portfolio

A small online-orders service plus the automated checks that prove it takes orders correctly, keeps stock
right, keeps each customer's data private, and stays fast enough.

[![CI](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/ci.yml)
[![Nightly](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml/badge.svg?branch=main)](https://github.com/AdderlyMH/restassured-api-portfolio/actions/workflows/nightly.yml)
[![Allure report](https://img.shields.io/badge/Allure-report-orange)](https://adderlymh.github.io/restassured-api-portfolio/)
[![k6 report](https://img.shields.io/badge/k6-report-7d64ff)](https://adderlymh.github.io/restassured-api-portfolio/perf/)

## What this project is

I built an orders service and then tested it the way I would test a real one. The service is an API (a program
that other programs call over the web): it stores customers, products with stock, and orders in a PostgreSQL
database. It is deliberately small; it exists so there is something real to test. The interesting part is the
testing around it: functional tests, contract tests, performance tests, and automation that runs them on every
change. Stack: Java 25, Spring Boot 4.2, PostgreSQL 18.7, REST Assured 7.0, JUnit 6.1, Pact JVM 4.7.7, k6 2.4.0.

| Part | In one sentence |
|------|-----------------|
| [`orders-api`](orders-api) | The service, built with Spring Boot (a common Java framework for web services): logins, stock control and an order lifecycle (created, paid, shipped, cancelled). |
| [`api-tests`](api-tests) | 98 black-box tests (they use the API only from the outside, like a real client) written with REST Assured (a Java library for testing APIs), plus database checks. |
| [`shipping-consumer`](shipping-consumer) | A small shipping client that records, with Pact (a contract-testing tool), exactly what it needs from the orders API, so the API cannot break it by accident. |
| [`perf-tests`](perf-tests) | Scripts for k6 (a load-testing tool) that send many requests and fail if the API gets too slow or starts returning errors. |
| [GitHub Actions](.github/workflows) | The automation that runs all of the above on every pull request and every night. |

## What it proves

| What could go wrong in an orders system | Which check catches it | How often it runs |
|---|---|---|
| An order is accepted when there is not enough stock | API test expects the refusal 409 "insufficient stock" and checks that nothing changed ([OrdersApiTest](api-tests/src/test/java/org/example/apitests/orders/OrdersApiTest.java)) | Every pull request and every night |
| Many people buy the last items at the same moment | 8 orders sent at once for a product with 3 in stock: exactly 3 succeed, stock ends at 0, never below ([OrderCreationPersistenceTest](api-tests/src/test/java/org/example/apitests/persistence/OrderCreationPersistenceTest.java)) | Every pull request and every night |
| A customer sees another customer's order | Alice asks for Bob's order and gets 404 "not found", so she cannot even tell it exists ([OrdersApiTest](api-tests/src/test/java/org/example/apitests/orders/OrdersApiTest.java)) | Every pull request and every night |
| A shipped or cancelled order changes status again | API tests expect a refusal (409) for forbidden changes: shipped to cancelled, created to shipped, cancelled to paid ([OrderStatusFlowTest](api-tests/src/test/java/org/example/apitests/orders/OrderStatusFlowTest.java)) | Every pull request and every night |
| The shipping team's system breaks because the orders API renamed or removed a field | Pact contract: 5 recorded interactions replayed against the real API ([details](docs/contract-tests.md)) | Every pull request |
| The API gets slow under load | k6 thresholds (pass/fail limits): 95 % of requests under 500 ms, under 1 % errors, no planned requests skipped | Smoke on every pull request, load every night |
| A library with a known security problem sneaks in | Dependabot (a bot that proposes updates) and its alerts; OSV-Scanner and Trivy (free security scanners) with a written [policy](docs/dependency-and-security-policy.md) | Dependabot weekly; scans by hand, last on 2026-12-11 |
| Tests leave junk data in the database | The suite records row counts at the start, deletes what it created, and fails if anything differs | After every API test run, plus a nightly row-count check |
| Development and tests use different database versions | A test fails the build if any PostgreSQL version tag differs ([PostgresImageConsistencyTest](test-support/src/test/java/org/example/testsupport/PostgresImageConsistencyTest.java)) | Every pull request |

## Results

Measured on 2026-12-12 unless noted. "Local" means my run from a clean checkout (Windows 11, Ryzen 5 7535HS,
Docker Desktop 29.10); "CI" means GitHub Actions on `main` (commit `4eeba38`), read from the public run data.

| What | Result | Source |
|------|--------|--------|
| Default build: orders-api's own tests (logic, web layer, database), Pact consumer tests, version check | 79 passed (73 + 5 + 1) | Local, and CI check `build test results` on `main` |
| Black-box API tests | 98 passed, in both modes | Local, and CI check `api-tests results` on `main` |
| Contract tests | 5 of 5 interactions verified (11 tests in the job) | Local, and CI check `contract-tests results` on `main` |
| k6 smoke, 1 minute, 2 virtual users | p95 143.4 ms, 0 % failed, 0 dropped, all 6 thresholds passed | Local |
| k6 smoke in CI (`perf-smoke`) | Passed all thresholds | CI on `main`; the exact numbers sit in a run artifact that needs a GitHub login, so I do not quote them |
| k6 load, 6.5 minutes, peak 5 iterations/s | p95 56.4 ms, 0 dropped iterations, 0 % failed, 3,762 requests | CI Nightly of 2026-12-11, [published JSON](https://adderlymh.github.io/restassured-api-portfolio/perf/load-summary.json) |

p95: 95 % of requests were faster. Dropped: planned rounds of 3 requests k6 could not start in time. Live: [Allure test report](https://adderlymh.github.io/restassured-api-portfolio/),
[k6 load report](https://adderlymh.github.io/restassured-api-portfolio/perf/); more in [performance-tests.md](docs/performance-tests.md#results).

### Screenshots

| ![Allure overview: 98 test cases, 100 % passed, 10 suites](docs/images/allure-overview.png) | ![Allure test "8 concurrent orders for a product with stock 3" with its SQL steps and the query result](docs/images/allure-test-sql-step.png) |
|---|---|
| ![k6 load report of 2026-12-11: request rate, p95 and failed requests over time](docs/images/k6-report.png) | ![All 8 checks passed on main: build, api-tests, contract-tests, perf-smoke and their test results](docs/images/pr-checks.png) |

## Try it yourself, step by step (Windows 11)

Times are what I measured on 2026-12-12 with download caches already filled. On a new PC the first build and the
first Docker start also download dependencies and images, so they take a few minutes longer.

**Part 1. Install the tools** (a few minutes each, mostly download time)

| Tool | What it is | How to install |
|------|------------|----------------|
| Git | Version control | [Git for Windows](https://git-scm.com/download/win), default options |
| JDK 25 | The Java Development Kit | Oracle JDK 25 or [Eclipse Temurin 25](https://adoptium.net/) (its installer can set `JAVA_HOME`) |
| Docker Desktop | Runs software in isolated boxes called containers | [docker.com](https://www.docker.com/products/docker-desktop/); accept WSL 2 (the Linux layer it uses) if asked, then start it |
| k6 (optional) | Load-testing tool, only for Part 6 | The v2.4.0 `.msi` (name ends in `windows-amd64.msi`) from [k6 releases](https://github.com/grafana/k6/releases) |

`JAVA_HOME` tells tools where Java lives. If the check below does not print your JDK folder, set it once (use
your real folder) and open a new PowerShell window:
`[Environment]::SetEnvironmentVariable('JAVA_HOME', 'C:\Program Files\Java\jdk-25.0.5.1', 'User')`

```powershell
git --version; java -version; $env:JAVA_HOME; docker info --format '{{.ServerVersion}}'; k6 version
```
You should see (2 s): `git version 2.x`, `java version "25..."`, your JDK folder, a Docker version such as
`29.10.1` (an error means Docker Desktop is not running), and `k6.exe v2.4.0`.

**Part 2. Get the code and build it** (51 s)
```powershell
git clone https://github.com/AdderlyMH/restassured-api-portfolio.git
cd restassured-api-portfolio
.\mvnw.cmd verify
```
`mvnw.cmd` is the Maven Wrapper: it fetches the right version of Maven, the Java build tool. You should see:
`BUILD SUCCESS`, 79 tests in total (orders-api `Tests run: 73`), 0 failures.

**Part 3. Start the API and call it** (30 s)
```powershell
docker compose up -d --build --wait
$pair = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes('admin:admin123'))
(Invoke-RestMethod http://localhost:8080/products -Headers @{ Authorization = "Basic $pair" }).content | Format-Table id, sku, name, price, stock
```
You should see: both containers `Healthy`, then 5 products from `KB-001 Mechanical Keyboard` to `CB-USB USB-C
Cable`. Swagger UI (a web page that lists every endpoint and lets you try it) is at
http://localhost:8080/swagger-ui.html; click "Authorize" and use `admin` / `admin123`.

**Part 4. Run the API tests and open the report** (38 s, 49 s, then 12 s)
```powershell
.\mvnw.cmd -Papi-tests -pl api-tests -am verify "-DBASE_URL=http://localhost:8080"
.\mvnw.cmd -Papi-tests -pl api-tests -am verify
.\mvnw.cmd -Papi-tests -pl api-tests allure:serve
```
The first tests the API from Part 3; the second starts its own database and API in Docker (image from Part 3)
and removes them afterwards; the third opens the Allure report (every test with its requests and SQL queries)
in your browser, Ctrl+C stops it. You should see: `Tests run: 98, Failures: 0` twice, and 98 passed in the report.

**Part 5. Run the contract tests** (34 s)
```powershell
.\mvnw.cmd -Pcontract-tests -pl shipping-consumer,orders-api -am verify
```
You should see: `Verifying a pact between shipping-service and orders-api` five times, then `BUILD SUCCESS`.

**Part 6. Run the performance smoke test** (26 s for a fresh stack, then 66 s)
```powershell
docker compose down -v; docker compose up -d --wait
k6 run perf-tests\scenarios\smoke.js
```
Orders created by k6 cannot be deleted, so it gets an empty database. You should see: six `✓` threshold lines
and `failed: 0.00%` (my run: p95 143.4 ms, 300 requests).

**Part 7. Stop and clean up** (3 s): `docker compose down -v`. You should see the containers, the network and
the volume `restassured-api-portfolio_postgres-data` removed.

**Flags and profiles.** `-Papi-tests` and `-Pcontract-tests` are Maven profiles that add those suites;
`-DBASE_URL=...` points the API tests at a running API; `"-Dgroups=smoke"` runs only the quick tests;
`"-DexcludedGroups=db" "-DDB_CHECKS=false"` skips everything that needs the database; `-e LOAD_PEAK=12` changes
the k6 peak. Details: [testing guide](docs/testing-guide.md), [performance tests](docs/performance-tests.md).
**macOS and Linux:** the same steps, with `./mvnw` instead of `.\mvnw.cmd` and `/` instead of `\` in paths.

## Why I built it this way

- **Black-box tests over HTTP only.** They see the API exactly as a client does, so they stay valid if I rewrite
  the inside of the service.
- **Real PostgreSQL in Docker instead of mocks.** Row locks, transactions and rollbacks only behave for real on a
  real database. Testcontainers (a library that starts containers from a test) starts one per run.
- **Unique data per test and a cleanup check instead of TRUNCATE (emptying tables).** Tests run in parallel, in
  random order, next to seed data. At the start the suite notes the highest id in each table; at the end it
  deletes everything above it and fails if the counts differ, so the seed data survives.
- **Pact so the API cannot silently break its consumer.** API tests show what the API does; the contract shows
  which parts another team depends on.
- **k6 thresholds that fail the build.** A slow p95, 1 % errors or more, or a dropped round turns the job red.
- **I measured the ceiling and found BCrypt.** The API checks the password on every request, and BCrypt (a
  password check that is slow on purpose) costs about 65 ms of CPU each time; a health check without login takes
  about 5 ms. My stress run (2026-12-11, 6-core laptop) broke at about 60 requests per second. Lesson: measure
  before choosing load targets; the fix (an authentication cache or a cheaper hash) is an API change.
- **One PostgreSQL version everywhere, enforced by a test.** Compose and both test setups use `postgres:18.7`.
- **Dependabot plus scanning, with a written policy.** Every pinned version records the id of the security
  warning, the scan date and when to remove it. Findings without a fix are listed, not hidden.
- **No cloud deployment.** I wanted free services only: GitHub Actions, GitHub Pages and Docker on my machine.

## How the automation works

Every pull request runs four jobs in parallel on GitHub Actions: `build`, `api-tests` and `contract-tests` must
pass before merging; `perf-smoke` runs the k6 smoke but does not block. Every night at 06:00 UTC another workflow
runs the full API suite twice (once in its own containers, once against Docker Compose with a row-count check)
and a 6.5-minute k6 load test, then publishes the [Allure report](https://adderlymh.github.io/restassured-api-portfolio/)
and the [k6 report](https://adderlymh.github.io/restassured-api-portfolio/perf/) to GitHub Pages. Details:
[ci-and-nightly.md](docs/ci-and-nightly.md).

## Known limits

- The service is small on purpose: 12 endpoints, no payments, no real shipping. No cloud deployment, so no
  production-like network, scaling or monitoring.
- Against an already running API (`BASE_URL` mode), the cleanup assumes nobody else writes to that database.
- The local k6 ceiling varies between runs (one stress run broke at 20 iterations/s, another held 40).
- The `postgres:18.7` image has security findings from its makers with no fix yet, listed in the
  [security policy](docs/dependency-and-security-policy.md#known-findings-without-a-fix).

## Troubleshooting

| Problem | Fix |
|---|---|
| `failed to connect to the docker API`, or Testcontainers says `Could not find a valid Docker environment` | Start Docker Desktop and wait until `docker info` answers. |
| `port is already allocated` or `ports are not available` for 8080 or 5433 | Find the owner with `Get-NetTCPConnection -LocalPort 8080 -State Listen` and stop it, or stop the other Compose project. |
| `The JAVA_HOME environment variable is not defined correctly`, or `release version 25 not supported` | Point `JAVA_HOME` at the JDK 25 folder (Part 1), open a new PowerShell window, check `java -version`. |
| `Docker image orders-api:local not found` | Run `docker compose build api`, then the API tests again. |
| PostgreSQL will not start after a major version change (`database files are incompatible with server`) | Drop the old volume: `docker compose down -v`. |
| CI fails with `429 Too Many Requests` from Maven Central | A temporary rate limit: re-run the failed job. |
| Git warns `LF will be replaced by CRLF` | Harmless; `.gitattributes` keeps files that run in Linux on LF. |
| Tests fail after a long break or after pulling new code | Old containers or an old image: `docker compose down -v`, then `docker compose build api`. |

## Glossary

- **REST API**: a service that other programs call over HTTP, the protocol of the web.
- **Endpoint**: one address of the API plus a method, such as `GET /orders/{id}`.
- **Contract test**: checks that two services still agree on the messages they exchange.
- **Pact**: the tool that records the contract on the consumer side and replays it against the provider.
- **Consumer and provider**: the consumer calls an API (shipping); the provider serves it (orders-api).
- **Testcontainers**: a library that starts real software, such as PostgreSQL, in Docker during a test.
- **p95**: the response time that 95 % of requests beat.
- **Threshold**: a pass/fail rule on a measured number, such as "p95 under 500 ms".
- **Smoke test / regression test**: a quick check that the basics work / a full check that nothing broke.
- **CI**: continuous integration, the automation that builds and tests every change.
- **Dependabot**: a GitHub bot that opens pull requests to update dependencies.
- **CVE**: a public id for a known security flaw, such as CVE-2026-6653.

## Where to go next

- [Architecture](docs/architecture.md): modules, endpoints, how the pieces connect, the [repo map](docs/architecture.md#repo-map)
- [Testing guide](docs/testing-guide.md): API test modes, tags, data strategy, Allure
- [Contract tests](docs/contract-tests.md): the five interactions and how verification works
- [Performance tests](docs/performance-tests.md): profiles, thresholds, results, the capacity ceiling
- [CI and nightly](docs/ci-and-nightly.md): every job and check
- [Dependency and security policy](docs/dependency-and-security-policy.md): scans, overrides, known findings
- [CLAUDE.md](CLAUDE.md): working notes and guard rules for contributors

## About me and licence

Adderly Mejía, SDET / QA Automation Engineer: [LinkedIn](https://www.linkedin.com/in/adderly-mej%C3%ADa-229403139),
[GitHub](https://github.com/AdderlyMH). This project is released under the [MIT licence](LICENSE), copyright 2026 AdderlyMH.
