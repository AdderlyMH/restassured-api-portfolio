# CI and nightly runs

How GitHub Actions builds and tests every change, and what runs every night.

## Contents

- [Pull request checks](#pull-request-checks)
- [Nightly run](#nightly-run)
- [Published reports](#published-reports)
- [Conventions](#conventions)
- [Latest measured runs](#latest-measured-runs)

## Pull request checks

[`ci.yml`](../.github/workflows/ci.yml) (workflow `CI`) runs on every pull request, every push to `main` and by
hand. All jobs run on `ubuntu-latest` with JDK 25 (Temurin) and the Maven Wrapper, in parallel:

| Job | What it does | Required on `main` |
|-----|--------------|--------------------|
| `build` | `./mvnw -B -ntp verify`: orders-api unit, slice and Testcontainers tests, the test-support image check and the shipping-consumer pact tests. Check `build test results`. | yes |
| `api-tests` | Builds `orders-api:local` with BuildKit (`type=gha` cache), then runs the full API suite in containers mode. Check `api-tests results`; the job summary prints the random-order seed and the replay command. | yes |
| `contract-tests` | `./mvnw -B -ntp -Pcontract-tests -pl shipping-consumer,orders-api -am verify`: writes the pact and verifies it against orders-api. Keeps the pact as the artifact `pacts` and lists the verified interactions in the job summary. Check `contract-tests results`. | yes |
| `perf-smoke` | Builds the image, starts its own compose stack (`docker compose up -d --wait --wait-timeout 180 --no-build`), runs the k6 smoke (2 VUs, 1 minute). A threshold breach fails it. Artifact `k6-smoke`; p50/p95/p99 per step, failure rate and iterations in the job summary; `docker compose down -v` always. | no (the owner decides once it has run green for a while) |

Test results appear as checks, Surefire reports and Allure results are kept as artifacts for 7 days. Outdated PR
runs are cancelled; runs on `main` never are. The job ids `build`, `api-tests` and `contract-tests` are required
status checks, so they must not be renamed. A Dependabot PR is merged only when `build`, `api-tests`,
`contract-tests` and `perf-smoke` all pass.

## Nightly run

[`nightly.yml`](../.github/workflows/nightly.yml) (workflow `Nightly`) runs at 06:00 UTC and by hand, always from
`main`:

- `regression`: the full API suite in containers mode. It keeps going past failures so the results are
  uploaded, then fails at the end.
- `compose`: the suite against `docker compose up` with `-DBASE_URL=http://localhost:8080`. It counts the rows
  of the four tables before and after with `psql` and fails if they differ.
- `perf`: the k6 load scenario with `LOAD_PEAK: "5"` (5 it/s, 15 requests/s) on its own runner and compose stack
  (artifact `k6-load`), timeout 25 minutes.
- `report` (needs `regression` and `perf`): builds the Allure report with trend history restored from the
  published site, adds an `executor.json` that links the report to the workflow run, and copies the k6
  `load.html` and `load-summary.json` under `/perf/`. A missing k6 result writes a notice and never blocks the
  Allure report.
- `deploy`: publishes the site to GitHub Pages with `actions/deploy-pages` (no gh-pages branch).

Contract tests do not run nightly; they run on every PR.

## Published reports

- Allure report (API tests, with trends): https://adderlymh.github.io/restassured-api-portfolio/
- k6 load report: https://adderlymh.github.io/restassured-api-portfolio/perf/
  (JSON: https://adderlymh.github.io/restassured-api-portfolio/perf/load-summary.json)

## Conventions

- Every CI run keeps `DB_CHECKS` on.
- Workflows use `shell: bash` (so `pipefail` keeps Maven's exit code through `tee`) and `./mvnw -B -ntp`.
- Actions are pinned by major tag (for example `actions/checkout@v7`); Dependabot proposes new majors.
- `mvnw` must stay mode 100755 in git and use LF line endings (`.gitattributes`); workflow files stay LF.
- Lint the workflows locally:

```powershell
docker run --rm -v "${PWD}:/repo" -w /repo rhysd/actionlint:latest
```

## Latest measured runs

Read from the public GitHub API on 2026-12-12:

- CI on `main`, commit `4eeba38` (2026-12-12): `build`, `api-tests`, `contract-tests` and `perf-smoke` all
  succeeded. Checks: `build test results` 79 passed, `api-tests results` 98 passed, `contract-tests results` 11
  passed. Wall time from start to the last job: about 2.5 minutes (`perf-smoke` is the longest).
- Nightly of 2026-12-11 (published to Pages at 23:21 UTC): k6 load at `LOAD_PEAK=5`, p95 56.4 ms, 0 dropped
  iterations, 0.00 % failed requests, 3,762 requests in 6.5 minutes.
