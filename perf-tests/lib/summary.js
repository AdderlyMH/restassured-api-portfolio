// End-of-test output without remote imports: a compact text summary on stdout plus the full end-of-test data as
// <RESULTS_DIR>/<scenario>-summary.json. Defining handleSummary turns k6's own text summary off, hence the text
// here. Every metric is optional: a step without requests, no p(99) or no dropped_iterations print "-".
import { RESULTS_DIR, STEPS } from './config.js';

function value(metrics, name, key) {
  const metric = metrics[name];
  const v = metric && metric.values ? metric.values[key] : undefined;
  return typeof v === 'number' && Number.isFinite(v) ? v : undefined;
}

const ms = (v) => (v === undefined ? '-' : `${v.toFixed(1)}ms`);
const pct = (v) => (v === undefined ? '-' : `${(v * 100).toFixed(2)}%`);
const num = (v, digits = 0) => (v === undefined ? '-' : v.toFixed(digits));
const pad = (text, width) => String(text).padEnd(width);

function trendRow(metrics, label, name) {
  // k6 reports a (sub)metric without samples as all zeros, or not at all
  const empty = !metrics[name] || !value(metrics, name, 'max');
  const cols = ['med', 'p(90)', 'p(95)', 'p(99)', 'max']
    .map((k) => pad(empty ? '-' : ms(value(metrics, name, k)), 11));
  return `  ${pad(label, 22)}${cols.join('')}${empty ? '(no requests)' : ''}`;
}

/** extraRows: optional [label, metric name] pairs printed after the steps (stress.js: one row per rate step). */
export function textSummary(scenario, data, extraRows = []) {
  const metrics = (data && data.metrics) || {};
  const lines = [`k6 ${scenario} summary`, '', 'thresholds:'];
  let thresholdCount = 0;
  for (const name of Object.keys(metrics).sort()) {
    const thresholds = metrics[name].thresholds || {};
    for (const expression of Object.keys(thresholds)) {
      thresholdCount++;
      lines.push(`  ${thresholds[expression].ok ? '✓' : '✗'} ${name}: ${expression}`);
    }
  }
  if (thresholdCount === 0) {
    lines.push('  (none)');
  }
  lines.push('', `http_req_duration       ${['med', 'p(90)', 'p(95)', 'p(99)', 'max'].map((h) => pad(h, 11)).join('')}`);
  lines.push(trendRow(metrics, 'all requests', 'http_req_duration'));
  for (const step of STEPS) {
    lines.push(trendRow(metrics, step, `http_req_duration{name:${step}}`));
  }
  for (const [label, name] of extraRows) {
    lines.push(trendRow(metrics, label, name));
  }
  const checkPasses = value(metrics, 'checks', 'passes');
  const checkFails = value(metrics, 'checks', 'fails');
  lines.push('',
    `requests:     ${num(value(metrics, 'http_reqs', 'count'))} (${num(value(metrics, 'http_reqs', 'rate'), 1)}/s)`,
    `failed:       ${pct(value(metrics, 'http_req_failed', 'rate'))}`,
    `checks:       ${(checkPasses || 0) + (checkFails || 0) === 0 ? '-' : pct(value(metrics, 'checks', 'rate'))}` +
      ` (${num(checkPasses)} passed, ${num(checkFails)} failed)`,
    `iterations:   ${num(value(metrics, 'iterations', 'count'))} (${num(value(metrics, 'iterations', 'rate'), 2)}/s)`,
    `dropped:      ${num(value(metrics, 'dropped_iterations', 'count') || 0)} iterations`,
    `max VUs:      ${num(value(metrics, 'vus_max', 'max') || value(metrics, 'vus_max', 'value'))}`,
    '');
  return lines.join('\n');
}

/** handleSummary for a scenario: text on stdout, the raw data as JSON in the results folder. */
export function summaryFor(scenario, extraRows = []) {
  return (data) => ({
    stdout: `\n${textSummary(scenario, data, extraRows)}\n`,
    [`${RESULTS_DIR}/${scenario}-summary.json`]: JSON.stringify(data),
  });
}
