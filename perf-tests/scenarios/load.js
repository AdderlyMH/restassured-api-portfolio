// Load: an open model in iterations per second (ramping-arrival-rate), so a slow API cannot slow the test down;
// new iterations keep arriving and, when no VU is free, are dropped (and fail the dropped_iterations threshold).
// One iteration is 3 requests (GET /products, POST /orders, GET /orders/{id}).
//
// Capacity limit: every authenticated request costs about 65 ms of BCrypt CPU (HTTP Basic is verified on every
// stateless request), which caps the API at roughly 60–120 req/s (20–40 it/s, varying run to run) on a
// 6-core/12-thread machine with k6 on the same machine, and lower on a GitHub runner. The peak is therefore
// LOAD_PEAK it/s (default 8 = 24 req/s), well below that ceiling; find the ceiling of a machine with stress.js.
// Runs nightly (nightly.yml, job perf), which sets LOAD_PEAK to 5 (15 req/s) for the 4-vCPU runner:
//   k6 run perf-tests/scenarios/load.js
//   k6 run -e LOAD_PEAK=12 perf-tests/scenarios/load.js
import { LOAD_PEAK, SUMMARY_TREND_STATS, thresholds } from '../lib/config.js';
import { createProducts, orderFlow, warmUp } from '../lib/flow.js';
import { summaryFor } from '../lib/summary.js';

const HALF = Math.max(1, Math.round(LOAD_PEAK / 2));

export const options = {
  scenarios: {
    load: {
      executor: 'ramping-arrival-rate',
      startRate: 2,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: 300,
      stages: [
        { target: HALF, duration: '1m' }, // ramp up 2 -> LOAD_PEAK/2 it/s
        { target: HALF, duration: '3m' }, // hold LOAD_PEAK/2 it/s
        { target: LOAD_PEAK, duration: '2m' }, // ramp up to LOAD_PEAK it/s
        { target: 0, duration: '30s' }, // ramp down
      ],
    },
  },
  thresholds: Object.assign(thresholds(), { dropped_iterations: ['count==0'] }),
  summaryTrendStats: SUMMARY_TREND_STATS,
};

export function setup() {
  const productIds = createProducts();
  warmUp(productIds);
  return { productIds };
}

export default function (data) {
  orderFlow(data.productIds);
}

export const handleSummary = summaryFor('load');
