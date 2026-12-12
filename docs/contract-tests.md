# Contract tests (Pact)

A contract test checks that two services still agree on the messages they exchange. This page explains the
contract between the shipping service (consumer) and orders-api (provider).

## Contents

- [Why contract tests](#why-contract-tests)
- [How it works](#how-it-works)
- [The five interactions](#the-five-interactions)
- [Running them](#running-them)
- [How the tags are wired](#how-the-tags-are-wired)
- [Moving to a Pact Broker later](#moving-to-a-pact-broker-later)

## Why contract tests

The api-tests prove that orders-api behaves as specified; they cannot tell which of that behaviour a client
actually relies on. Consumer-driven contracts close that gap: `shipping-consumer` (a plain Java client a shipping
service would use) records, with [Pact JVM](https://docs.pact.io/implementation_guides/jvm) 4.7.7, exactly the
requests it sends and the response fields it reads. orders-api then replays that pact against itself on every
PR. Renaming or dropping a field shipping reads (for example `customerId`) fails the provider verification even
though orders-api's own tests may still pass; adding fields, or changing ones nobody reads, does not.

## How it works

- Consumer `shipping-service`, provider `orders-api`, Pact specification V4. The client (`OrdersClient`:
  `paidOrders(page, size)`, `order(id)`, `markShipped(id)`) is a tolerant reader: it models only `id`,
  `customerId`, `status`, `total`, `items[productId, sku, quantity]` and the page fields, and ignores the rest.
  A 404 becomes `OrderNotFoundException`, a 409 becomes `ShippingConflictException` with `currentStatus`.
- Bodies use type/regex matchers; only status codes, order status values and problem type URIs are exact.
- Shipping needs an ADMIN user, but the pact holds no real credentials: `Authorization` is matched by the regex
  `Basic .+` with a `shipping:placeholder` example, and the provider test swaps in the real admin credentials.
- The provider test (`OrdersApiPactVerificationTest`) boots the real application on a random port (security
  filter chain, `GlobalExceptionHandler`, no MockMvc) on a Testcontainers PostgreSQL 18 with the Flyway schema
  and seed. Provider states create a fresh customer, product and order per interaction; seeded rows are never
  modified.
- The pact (`shipping-consumer/target/pacts/shipping-service-orders-api.json`) is a build output, not committed.
  The verification fails with a clear message if the pact folder is missing or empty; it never passes silently.

```mermaid
flowchart LR
    C["shipping-consumer tests<br/>(OrdersClient, JUnit 5 + Pact)"] -->|HTTP| M["Pact mock server"]
    M --> P["pact file<br/>shipping-consumer/target/pacts<br/>(CI artifact: pacts)"]
    P --> V["orders-api verification<br/>Spring Boot on a random port<br/>Testcontainers Postgres<br/>provider states"]
    V --> K["contract-tests check<br/>on the PR"]
```

## The five interactions

| # | Provider state | Request | Expected response |
|---|----------------|---------|-------------------|
| a | paid orders exist | `GET /orders?status=PAID&page=0&size=20` | 200, page whose `content` are orders with status `PAID` |
| b | a PAID order exists | `GET /orders/{orderId}` (id injected by the provider state) | 200, order with status `PAID` |
| c | no order with id 999999 exists | `GET /orders/999999` | 404 `application/problem+json`, type `.../problems/not-found` |
| d | a PAID order exists | `PATCH /orders/{orderId}/status` `{"status":"SHIPPED"}` | 200, order with status `SHIPPED` |
| e | a CREATED order exists | `PATCH /orders/{orderId}/status` `{"status":"SHIPPED"}` | 409 `application/problem+json`, type `.../problems/invalid-status-transition`, `currentStatus` `CREATED` |

Measured on 2026-12-12 (local run, and CI job `contract-tests` on `main`): 11 tests passed (test-support 1,
shipping-consumer 5, provider verification 5), all 5 interactions verified.

## Running them

```powershell
# Plain build: the consumer tests run and write the pact (fast, no Docker); orders-api skips the verification
.\mvnw.cmd verify
.\mvnw.cmd -pl shipping-consumer test

# Consumer tests, then the provider verification only (Docker must be running). About 35 s on a warm machine.
.\mvnw.cmd -Pcontract-tests -pl shipping-consumer,orders-api -am verify

# Verify pacts from another folder
.\mvnw.cmd -Pcontract-tests -pl orders-api -am verify "-Dpact.folder=C:/path/to/pacts"
```

## How the tags are wired

The provider verification is tagged `pact`. The root properties `orders-api.test.groups` (empty) and
`orders-api.test.excludedGroups` (`pact`) feed orders-api's Surefire `groups`/`excludedGroups`; the profile
`contract-tests` flips them. So a plain `verify` runs the consumer tests (no Docker) and skips the verification,
and `-Dgroups=` on the command line does not reach orders-api.

`groovy.version` is pinned to 4.0.33 in `orders-api/pom.xml`, because Pact 4.7.7 is built against Groovy 4 while
Spring Boot 4.2 manages Groovy 5. Groovy only reaches orders-api's test classpath.

## Moving to a Pact Broker later

There is no Pact Broker yet; the pact travels as the CI artifact `pacts`. The `contract-tests` job in
[ci.yml](../.github/workflows/ci.yml) has a comment with the steps for PactFlow (secrets `PACT_BROKER_BASE_URL`
and `PACT_BROKER_TOKEN`): publish the pact tagged with the commit, let orders-api verify pacts fetched from the
broker and publish the results, then gate deployments with `can-i-deploy`.
