# Dependency and security policy

How dependencies are kept up to date, how they are scanned, and what is known and not yet fixed.

## Contents

- [Scanning](#scanning)
- [Updates](#updates)
- [Overrides](#overrides)
- [Known findings without a fix](#known-findings-without-a-fix)

## Scanning

From the repo root, with Docker running:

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

An SBOM (software bill of materials) is a list of every library in the build with its version. Findings without a
fix are listed below, never silenced.

## Updates

[Dependabot](../.github/dependabot.yml) opens grouped minor/patch PRs every Monday (07:00, America/Lima) for
Maven (all modules), GitHub Actions, the Dockerfile and `docker-compose.yml`; majors come as separate PRs, and
majors of Spring Boot, Flyway and allure-maven are ignored (decided by hand). PostgreSQL majors are never taken
from Dependabot: docker-compose.yml and both Testcontainers images (test-support, api-tests) pin the same exact
18.x tag, `PostgresImageConsistencyTest` fails the build if they differ, and a new major is a planned upgrade by
hand. Dependabot security updates and alerts are enabled in the repository settings.

A Dependabot PR is merged only when `build`, `api-tests`, `contract-tests` and `perf-smoke` pass. The base images
are pinned to exact tags (`eclipse-temurin:25.0.5.1_2-jdk`/`-jre`, `postgres:18.7`) so Dependabot can propose new
builds; the runtime stage also runs `apt-get upgrade` so Ubuntu security fixes land before the next Temurin
rebuild.

## Overrides

The rule: fix a flagged dependency with a newer Spring Boot 4.2.x parent if one has the fix; otherwise override
the Boot property in the root pom (`postgresql.version`, `tomcat.version`, ...) or, for a library Boot does not
manage, pin it in the root `dependencyManagement` through a property. Every override carries a comment with the
advisory ids and the scan date, is listed here, and is removed once Boot (or the dependency that brings it)
catches up.

Current overrides (root `pom.xml`, each with its advisory ids and date in a comment). Neither library is managed
by Spring Boot; both reach only the test classpath (shipping-consumer, orders-api) through Pact 4.7.7 ->
`io.pact.plugin.driver:core` 1.2.4:

| Property | Pins | Advisories (scan of 2026-12-11) | Remove when |
|---|---|---|---|
| `guava.version` 33.8.0-jre | `com.google.guava:guava` (was 33.4.8-jre) | GHSA-xxph-c9ww-hj94 | Pact's plugin driver brings guava >= 33.7.2 |
| `bouncycastle.version` 1.87 | `bcprov`/`bcpkix`/`bcutil-jdk18on` (were 1.81/1.81.1) | GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26, GHSA-p93r-85wp-75v3, GHSA-wg6q-6289-32hp | Pact's plugin driver brings bcprov >= 1.85 and bcpkix >= 1.84 |

To remove one: delete the property and its `dependencyManagement` entries, run
`.\mvnw.cmd dependency:tree "-Dincludes=com.google.guava,org.bouncycastle"`, rescan the SBOM; keep the pin if the
advisory comes back. A future override of a Boot-managed version (for example `postgresql.version`,
`tomcat.version`) works the same way: set the property in the root pom with the advisory id and date, and remove
it once a Boot 4.2.x release manages a fixed version.

`groovy.version` 4.0.33 in `orders-api/pom.xml` is not a security override: Pact 4.7.7 needs Groovy 4 (Boot
manages 5.x); keep it until a Pact release supports Groovy 5.

Never take Flyway 13.x, allure-maven 3.x or a Spring Boot major without a deliberate, by-hand decision.

## Known findings without a fix

Trivy, 2026-12-11; `orders-api:local` has none. `postgres:18.7` (the newest PostgreSQL 18 image, used only for
local development, CI and tests, never exposed to the internet; this repo does not build it) reports:

- 19 HIGH/CRITICAL Debian CVEs with no Debian fix yet (status `affected`/`fix_deferred`), including the CRITICAL
  CVE-2026-6653 in libxml2 (denial of service via crafted XML; PostgreSQL only parses XML if asked to);
- 4 HIGH Debian CVEs fixed in Debian but not yet in the image (CVE-2026-136270 glibc, CVE-2026-107494 and
  CVE-2026-124709 openssl, CVE-2026-124851 zstd): they disappear with the next rebuild of the official image
  (`docker compose pull`, or Dependabot's next `postgres` tag);
- 26 Go standard-library CVEs (1 CRITICAL, CVE-2025-68121) in `/usr/local/bin/gosu`, built with Go 1.24.6 by the
  image maintainers; gosu only drops privileges at container start and does no networking;
- a "secret" `/etc/ssl/private/ssl-cert-snakeoil.key`: the self-signed key of Debian's `ssl-cert` package, generated
  per image build and unused (SSL is off in this setup). Not a leaked credential.

None of these may reach the internet: a future cloud phase (AWS) must use a managed PostgreSQL or an image rebuilt
and rescanned without HIGH/CRITICAL findings.
