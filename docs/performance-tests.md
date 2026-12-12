# Performance tests (k6)

[k6](https://grafana.com/docs/k6/) 2.4 scripts in `perf-tests/` (plain JavaScript, not a Maven module) with
pass/fail thresholds: a smoke on every PR and a load run every night.

## Contents

- [Scenarios and flow](#scenarios-and-flow)
- [Thresholds](#thresholds)
- [Test data](#test-data)
- [Running k6](#running-k6)
- [Environment variables](#environment-variables)
- [Results](#results)
- [The capacity ceiling and the BCrypt finding](#the-capacity-ceiling-and-the-bcrypt-finding)

## Scenarios and flow

- **Flow** (one iteration, as alice, 3 requests, each in its own `group()` and with its own `name` tag so thresholds
  and the report are per step): list products (`GET /products?size=20`), create an order of 1 to 3 lines with
  quantity 1 to 5 (profiles in `perf-tests/data/order-profiles.json`, a `SharedArray`), read it back
  (`GET /orders/{id}`). Checks: status codes, `Location`, `id`, status `CREATED`, `total` > 0, items length.
- **smoke**: 2 VUs (virtual users) for 1 minute, 1 s think time.
- **load**: open model in iterations per second (`ramping-arrival-rate`): 2 -> `LOAD_PEAK`/2 in 1 min,
  `LOAD_PEAK`/2 for 3 min, -> `LOAD_PEAK` in 2 min, -> 0 in 30 s; preAllocatedVUs 50, maxVUs 300. `LOAD_PEAK`
  defaults to 8 it/s (24 requests/s) in the script, and the nightly job sets it to 5 it/s (15 requests/s) in
  `nightly.yml`.
- **stress** (manual only): 2-minute steps at 5, 10, 15, 20, 30, 40, 50 and 60 it/s (about 17 minutes if it never
  aborts; all 300 VUs preallocated) with p95 measured per step (requests tagged `rate:<n>`, transitions
  `rate:ramp`); it aborts at the first step whose p95 crosses `P95_MS`, which is the machine's ceiling.

Files: `lib/config.js` (env vars, `thresholds()`, `STEPS`), `lib/http.js` (`getAs`/`postAs` with Basic auth and a
`name` tag), `lib/checks.js`, `lib/flow.js`, `lib/summary.js` (own text summary and JSON; no remote imports),
`scenarios/smoke.js`, `load.js`, `stress.js`, `ci/job-summary.sh` (Markdown job summary from the JSON, with jq).

## Thresholds

A threshold is a pass/fail rule on a measured number:

- failure rate < `ERROR_RATE` (default 0.01, aborts the run early);
- p95 < `P95_MS` (default 500 ms), overall and per step;
- checks > 99 %;
- load and stress also require `dropped_iterations == 0`, so a saturated system fails visibly instead of quietly
  sending less load.

A breach makes k6 exit with code 99, which fails the CI job.

## Test data

`POST /orders` lowers stock under a row lock and there is no DELETE endpoint, while the seeded products have
little stock (CB-USB has 3). Ordering them would break the api-tests and, soon, the perf run itself (409
insufficient-stock). So `setup()`, as admin, creates 20 products `K6-<run id>-<n>` (price 9.99 to 99.99, stock
1,000,000), warms the API up and hands their ids to the VUs. It throws (status and body in the message, k6 exits
107) if anything is off, so a broken setup can never look like a pass.

Perf runs leave orders and products behind. Never point k6 at a database something else relies on (for example
the stack the api-tests use with `BASE_URL`), and never run it at the same time as the nightly row-count check. In
CI each run gets its own compose stack, removed with `docker compose down -v`. Locally, do the same afterwards.

## Running k6

Run from the repo root; paths are relative to it.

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

k6 skips the HTML export for very short runs, so nothing depends on the HTML: the JSON summary is the reliable
artifact. In CI, `K6_WEB_DASHBOARD_PORT=-1` exports without starting the dashboard server.

## Environment variables

Set with `-e NAME=value` or as environment variables: `BASE_URL` (default `http://localhost:8080`), `ADMIN_USER`,
`ADMIN_PASSWORD`, `ALICE_USER`, `ALICE_PASSWORD`, `P95_MS`, `ERROR_RATE`, `LOAD_PEAK` (load.js peak in iterations
per second; script default 8, the nightly job sets `LOAD_PEAK: "5"` in `nightly.yml`), `RESULTS_DIR` (default
`perf-tests/results`). Every run writes `perf-tests/results/<scenario>-summary.json` (git-ignored) and prints a
compact per-step summary.

Nightly k6 load report: **https://adderlymh.github.io/restassured-api-portfolio/perf/** (JSON:
https://adderlymh.github.io/restassured-api-portfolio/perf/load-summary.json)

## Results

| Date | Where | Scenario | p50 | p95 | p99 | Requests | Failure rate | Dropped | Result |
|------|-------|----------|-----|-----|-----|----------|--------------|---------|--------|
| 2026-12-11 | local | smoke | 68.6 ms | 81.6 ms | 117.1 ms | 5.2/s | 0.00 % | n/a | pass |
| 2026-12-11 | local | load (`LOAD_PEAK=8`) | 61.7 ms | 70.3 ms | 80.2 ms | 13.4/s (peak 24) | 0.00 % | 0 | pass, at most 50 VUs |
| 2026-12-11 | GitHub runner, Nightly (published on Pages) | load (`LOAD_PEAK=5`) | 53.3 ms | 56.4 ms | 60.0 ms | 3,762 in 6.5 min (9.6/s) | 0.00 % | 0 | pass |
| 2026-12-12 | local | smoke | 112.5 ms | 143.4 ms | 176.8 ms | 300 (4.6/s) | 0.00 % | 0 | pass |

Local runs: AMD Ryzen 5 7535HS 6C/12T, 31 GB RAM, Windows 11, Docker Desktop 29.10 with 12 CPUs / 15 GB, k6 on the
same machine, default thresholds. The 2026-12-12 smoke ran while containers of other projects were also running on
the machine, which is a likely reason its p95 is higher than the day before; it still passed every threshold.

Measured local ceiling (`k6 run perf-tests\scenarios\stress.js`, same machine, 2026-12-11): the run aborted at
the **20 it/s step (60 req/s)**, where p95 reached 527 ms (p90 156 ms, p99 1.24 s, max 2.08 s). The steps before it
held: p95 76 ms at 5 it/s, 75 ms at 10 and 125 ms at 15. The ceiling varies from run to run on a shared desktop
(an earlier run with steps up to 40 it/s held all of them, p95 119 ms at 40 it/s), so treat 20 it/s (about 60
req/s) as the conservative figure; the script's default load peak of 8 it/s (24 req/s) stays well below it, and
the nightly runs at 5 it/s (15 req/s) on a 4-vCPU runner.

## The capacity ceiling and the BCrypt finding

Every authenticated request costs about 65 ms of BCrypt CPU, because HTTP Basic is verified on every stateless
request: `/actuator/health` without credentials answers in about 5 ms, while any authenticated request (even one
with a wrong password, answered 401) takes about 65 ms. That caps the API at roughly 60 to 120 req/s on this
6C/12T machine (with k6 sharing it; stress.js broke at 60 req/s in its recorded run), and lower on a 4-vCPU GitHub
runner.

Load profiles must stay below that. `LOAD_PEAK` sets the peak (script default 8). The nightly job sets
`LOAD_PEAK: "5"` in `nightly.yml` as a conservative start for a GitHub runner, whose 4 vCPUs are shared by the
API, Postgres and k6; tune it there (not in the script default): raise it once real runner numbers exist, lower
it if the runner drops iterations. A cheaper password check (an authentication cache or a lower BCrypt cost)
would be a separate orders-api change, not part of the performance tests.
