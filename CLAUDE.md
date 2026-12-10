# restassured-api-portfolio

API portfolio repo: Spring Boot services plus (later) REST Assured API test suites against them.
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
```

Postgres is published on host port **5433** because a local PostgreSQL 18 service occupies 5432 on this
machine. Override the datasource with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
