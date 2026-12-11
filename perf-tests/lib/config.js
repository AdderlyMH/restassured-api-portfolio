// Everything a run can be tuned with, read from k6's __ENV (k6 run -e NAME=value ... or an environment variable).
// Defaults match the local docker compose stack.

function env(name, fallback) {
  const value = __ENV[name];
  return value === undefined || value === '' ? fallback : value;
}

function number(name, fallback) {
  const raw = env(name, String(fallback));
  const value = Number(raw);
  if (!Number.isFinite(value) || value <= 0) {
    throw new Error(`${name} must be a positive number, got "${raw}"`);
  }
  return value;
}

export const BASE_URL = env('BASE_URL', 'http://localhost:8080').replace(/\/+$/, '');

export const USERS = {
  admin: { username: env('ADMIN_USER', 'admin'), password: env('ADMIN_PASSWORD', 'admin123') },
  alice: { username: env('ALICE_USER', 'alice'), password: env('ALICE_PASSWORD', 'alice123') },
};

// Pass/fail limits: override them to prove a breach without editing code (k6 run -e P95_MS=1 ...).
export const P95_MS = number('P95_MS', 500);
export const ERROR_RATE = number('ERROR_RATE', 0.01);

// Peak arrival rate of load.js in iterations per second (1 iteration = 3 requests, so 8 = 24 req/s). Keep it below
// the API's ceiling: every authenticated request costs about 65 ms of BCrypt CPU (see README, "Capacity note").
export const LOAD_PEAK = number('LOAD_PEAK', 8);
if (!Number.isInteger(LOAD_PEAK) || LOAD_PEAK < 2) {
  throw new Error(`LOAD_PEAK must be an integer >= 2 (iterations per second), got "${LOAD_PEAK}"`);
}

// Where handleSummary writes <scenario>-summary.json; relative paths resolve against the working directory,
// so run k6 from the repository root.
export const RESULTS_DIR = env('RESULTS_DIR', 'perf-tests/results').replace(/[\\/]+$/, '');

// The request name tags of one flow iteration (lib/flow.js); thresholds and the summary are per step.
export const STEPS = ['GET /products', 'POST /orders', 'GET /orders/{id}'];

// Trend stats in the end-of-test data: p(99) is not among k6's defaults.
export const SUMMARY_TREND_STATS = ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'];

/** The common thresholds; load and stress add dropped_iterations. */
export function thresholds() {
  const result = {
    http_req_failed: [{ threshold: `rate<${ERROR_RATE}`, abortOnFail: true, delayAbortEval: '10s' }],
    http_req_duration: [`p(95)<${P95_MS}`],
    checks: ['rate>0.99'],
  };
  for (const step of STEPS) {
    result[`http_req_duration{name:${step}}`] = [`p(95)<${P95_MS}`];
  }
  return result;
}
