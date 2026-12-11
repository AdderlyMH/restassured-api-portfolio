// Smoke: 2 VUs for 1 minute with 1 s think time. Proves the flow works and stays fast under minimal load; runs on
// every PR (ci.yml, job perf-smoke). Run from the repository root:
//   k6 run perf-tests/scenarios/smoke.js
//   k6 run -e P95_MS=1 perf-tests/scenarios/smoke.js     # forces a threshold breach: exit code 99
import { sleep } from 'k6';
import { SUMMARY_TREND_STATS, thresholds } from '../lib/config.js';
import { createProducts, orderFlow, warmUp } from '../lib/flow.js';
import { summaryFor } from '../lib/summary.js';

export const options = {
  scenarios: {
    smoke: { executor: 'constant-vus', vus: 2, duration: '1m' },
  },
  thresholds: thresholds(),
  summaryTrendStats: SUMMARY_TREND_STATS,
};

export function setup() {
  const productIds = createProducts();
  warmUp(productIds);
  return { productIds };
}

export default function (data) {
  orderFlow(data.productIds);
  sleep(1);
}

export const handleSummary = summaryFor('smoke');
