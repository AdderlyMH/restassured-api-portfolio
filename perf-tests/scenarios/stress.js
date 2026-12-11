// Stress (manual only, not used in CI): finds the ceiling of a machine. The arrival rate steps through RATES
// (iterations per second, 2 minutes each, 10 s transitions); every request is tagged with the step it ran in
// (rate:<n>, transitions rate:ramp), so p95 is measured per step, not cumulatively. The run aborts once a step's
// p95 crosses P95_MS (or iterations are dropped); the first step whose threshold is ✗ is the ceiling.
// One iteration is 3 requests. It writes thousands of orders that cannot be deleted: run it only against a
// throwaway stack and "docker compose down -v" afterwards.
//   k6 run perf-tests/scenarios/stress.js
import exec from 'k6/execution';
import { P95_MS, SUMMARY_TREND_STATS, thresholds } from '../lib/config.js';
import { createProducts, orderFlow, warmUp } from '../lib/flow.js';
import { summaryFor } from '../lib/summary.js';

const RATES = [5, 10, 15, 20, 30, 40, 50, 60]; // about 17 minutes if no step aborts
const RAMP_S = 10;
const HOLD_S = 120;

// stages and, in parallel, the time window of each hold so an iteration can tell which step it belongs to
const stages = [];
const windows = [];
let t = 0;
for (const rate of RATES) {
  stages.push({ target: rate, duration: `${RAMP_S}s` }, { target: rate, duration: `${HOLD_S}s` });
  windows.push({ rate, from: (t + RAMP_S) * 1000, to: (t + RAMP_S + HOLD_S) * 1000 });
  t += RAMP_S + HOLD_S;
}

const perRate = {};
for (const rate of RATES) {
  perRate[`http_req_duration{rate:${rate}}`] = [
    { threshold: `p(95)<${P95_MS}`, abortOnFail: true, delayAbortEval: '20s' },
  ];
}

export const options = {
  scenarios: {
    stress: {
      executor: 'ramping-arrival-rate',
      startRate: 2,
      timeUnit: '1s',
      // All VUs up front: k6 can drop an iteration while it initialises a VU mid-run, and with abortOnFail on
      // dropped_iterations that would end the run before the API is actually saturated.
      preAllocatedVUs: 300,
      maxVUs: 300,
      stages,
    },
  },
  thresholds: Object.assign(thresholds(), perRate, {
    dropped_iterations: [{ threshold: 'count==0', abortOnFail: true }],
  }),
  summaryTrendStats: SUMMARY_TREND_STATS,
};

export function setup() {
  const productIds = createProducts();
  warmUp(productIds);
  return { productIds };
}

export default function (data) {
  const elapsed = Date.now() - exec.scenario.startTime;
  const window = windows.find((w) => elapsed >= w.from && elapsed < w.to);
  exec.vu.metrics.tags.rate = window ? String(window.rate) : 'ramp';
  orderFlow(data.productIds);
}

export const handleSummary = summaryFor('stress',
  RATES.map((rate) => [`${rate} it/s (${rate * 3} req/s)`, `http_req_duration{rate:${rate}}`]));
