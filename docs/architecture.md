# Architecture

How the pieces of this repository fit together: the modules, the API in short, and how the tests reach it.

## Contents

- [Modules](#modules)
- [How the pieces connect](#how-the-pieces-connect)
- [The orders API in short](#the-orders-api-in-short)
- [Running it locally](#running-it-locally)
- [Repo map](#repo-map)

## Modules

| Module              | What it is |
|---------------------|------------|
| `/` (root `pom.xml`) | Maven parent: Spring Boot 4.2.0 parent, dependency management, module list. |
| `orders-api`        | Spring Boot 4 / Java 25 service: customers, products with stock, orders with a status lifecycle, on PostgreSQL 18. HTTP Basic security, RFC 9457 problem details. |
| `test-support`      | Spring test infrastructure used by orders-api's own tests: the `postgres:18.7` Testcontainers configuration (`@ServiceConnection`) and the seeded test users. Its `PostgresImageConsistencyTest` fails the build if docker-compose.yml and the two Testcontainers images name different PostgreSQL tags. |
| `shipping-consumer` | Plain Java client of orders-api (no Spring) for a shipping service; its Pact tests record the contract orders-api must keep. See [contract-tests.md](contract-tests.md). |
| `api-tests`         | REST Assured 7 + JUnit 6 + Allure suite against the running API over HTTP only (Maven profile `api-tests`, not in the default build). See [testing-guide.md](testing-guide.md). |
| `perf-tests/`       | k6 performance tests (plain JavaScript, not a Maven module): smoke on every PR, load nightly. See [performance-tests.md](performance-tests.md). |

Versions: Java 25, Spring Boot 4.2.0, PostgreSQL 18 (`postgres:18.7`), Flyway 12, REST Assured 7.0.0,
JUnit 6.1, Allure 2.35.6 (CLI 2.46.2), Pact JVM 4.7.7, k6 2.4.0, Maven 3.10.3 through the Maven Wrapper.

`shipping-consumer` must stay listed before `orders-api` in the root pom: its tests write the pact file that
orders-api verifies in the same build, and nothing else orders the two modules.

## How the pieces connect

```mermaid
flowchart LR
    subgraph Docker
        API["orders-api<br/>Spring Boot, port 8080"]
        DB[("PostgreSQL 18<br/>host port 5433")]
        API --> DB
    end
    AT["api-tests<br/>REST Assured + JDBC checks"] -->|HTTP| API
    AT -->|SQL, verify and clean up| DB
    SC["shipping-consumer<br/>Pact consumer tests"] -->|writes| PACT["pact file<br/>(JSON contract)"]
    PACT -->|replayed against| API
    K6["perf-tests<br/>k6 scripts"] -->|HTTP load| API
    GH["GitHub Actions<br/>CI and Nightly"] -.runs.-> AT
    GH -.runs.-> SC
    GH -.runs.-> K6
```

- **api-tests** talk to the API over HTTP only. They also open a plain JDBC connection to the database, but only
  to check what the API wrote, to seed a few rows and to clean up after themselves.
- **shipping-consumer** never calls the real API in its tests: it talks to a Pact mock server and writes down
  what it sent and what it read. orders-api then replays that file against itself.
- **perf-tests** run against their own throwaway compose stack, because the orders they create cannot be deleted.

## The orders API in short

| Resource | Endpoints |
|----------|-----------|
| Customers | `POST /customers` (ADMIN), `GET /customers`, `GET /customers/{id}`, `GET /customers/me` |
| Products | `POST /products` (ADMIN), `GET /products`, `GET /products/{id}` |
| Orders | `POST /orders`, `GET /orders` (filter `status`, paging `page`/`size`/`sort`), `GET /orders/{id}`, `POST /orders/{id}/cancel`, `PATCH /orders/{id}/status` (ADMIN) |

- **Order lifecycle:** `CREATED -> PAID -> SHIPPED`, and `CREATED` or `PAID -> CANCELLED`. Any other move is a
  409. Creating an order locks the product rows and lowers the stock in one transaction (409
  `insufficient-stock` if there is not enough); cancelling puts the stock back.
- **Security:** HTTP Basic, stateless. `admin`/`admin123` (ADMIN) and `alice`/`alice123` (CUSTOMER, linked to the
  seeded customer Alice Smith). Customers only see their own orders: another customer's order answers 404, not
  403, so the API does not reveal that it exists.
- **Errors:** RFC 9457 problem details (`application/problem+json`), including 401 and 403.
- **Database:** Flyway migrations `V1__schema.sql` (tables `customer`, `product`, `orders`, `order_item`) and
  `V2__seed.sql` (2 customers, 5 products, 2 orders); Hibernate only validates the schema.
- **Docs:** Swagger UI at http://localhost:8080/swagger-ui.html, OpenAPI at http://localhost:8080/v3/api-docs,
  health at http://localhost:8080/actuator/health.
- **Manual requests:** [orders.http](orders.http) for the IntelliJ HTTP Client, environment `local` in
  [http-client.env.json](http-client.env.json).

## Running it locally

```powershell
.\mvnw.cmd verify                 # build + orders-api unit, slice and Testcontainers tests
docker compose up -d --build      # API on http://localhost:8080, Postgres on host port 5433
docker compose ps
curl.exe http://localhost:8080/actuator/health
docker compose logs -f api
docker compose down               # add -v to also drop the database volume

# Run the API from the host against the compose Postgres
docker compose up -d postgres
.\mvnw.cmd -pl orders-api -am spring-boot:run

# Package without tests
.\mvnw.cmd -DskipTests package
```

PostgreSQL is published on host port 5433, because a local PostgreSQL often holds 5432. Override the datasource
with `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`.

The Dockerfile copies every module's `pom.xml` (including `shipping-consumer` and `api-tests`, which the image
does not build) before building, so every module the root pom lists must exist in the build stage. The runtime
image is `eclipse-temurin:25.0.5.1_2-jre` plus `apt-get upgrade`; the build stage uses
`eclipse-temurin:25.0.5.1_2-jdk`.

## Repo map

```
.github/workflows/   ci.yml (every PR and push to main), nightly.yml (06:00 UTC)
.github/dependabot.yml
docs/                these guides, orders.http, http-client.env.json
orders-api/          the Spring Boot service (src/main), its own tests (src/test)
test-support/        Testcontainers configuration and test users for orders-api's tests
shipping-consumer/   Pact consumer: OrdersClient and OrdersClientPactTest
api-tests/           black-box REST Assured suite (profile api-tests)
perf-tests/          k6: lib/, data/, scenarios/ (smoke, load, stress), ci/job-summary.sh
docker-compose.yml   PostgreSQL 18.7 + orders-api:local
Dockerfile           two-stage build of orders-api
CLAUDE.md            working notes and guard rules for contributors (and AI assistants)
```
