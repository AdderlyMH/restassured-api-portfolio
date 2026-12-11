#!/usr/bin/env bash
# Prints a Markdown summary of a k6 run from its handleSummary JSON (never from the HTML dashboard, which k6 skips
# for short runs). Used by ci.yml (perf-smoke) and nightly.yml (perf):
#   bash perf-tests/ci/job-summary.sh perf-tests/results/smoke-summary.json "k6 smoke" >> "$GITHUB_STEP_SUMMARY"
# Never fails the job: a missing or unreadable file is reported as such.
set -uo pipefail

file=${1:?usage: job-summary.sh <summary.json> <title>}
title=${2:-k6}

echo "### $title"
if [ ! -s "$file" ]; then
  echo
  echo "No k6 summary at \`$file\`: k6 did not reach the end of the test (see the k6 step log)."
  exit 0
fi

if ! jq -r '
  def ms: if . == null then "-" else (. * 10 | round / 10 | tostring) + " ms" end;
  def pct: if . == null then "-" else (. * 10000 | round / 100 | tostring) + " %" end;
  def num: if . == null then "-" else (. * 10 | round / 10 | tostring) end;
  def step($m; $label): ($m[$label] // {}) as $s
    | (if ($s.values.max // 0) == 0 then {} else $s.values end) as $v # no samples: k6 reports zeros
    | "| \($label | sub("^http_req_duration\\{name:"; "") | sub("\\}$"; "") | if . == "http_req_duration" then "all requests" else . end) "
      + "| \($v.med | ms) | \($v["p(95)"] | ms) | \($v["p(99)"] | ms) | \($v.max | ms) | "
      + (if ($s.thresholds // {}) == {} then "-" else ([$s.thresholds[] | .ok] | if all then "✅" else "❌" end) end)
      + " |";
  .metrics as $m
  | "",
    "| Step | p50 | p95 | p99 | max | p95 threshold |",
    "|---|---|---|---|---|---|",
    step($m; "http_req_duration"),
    step($m; "http_req_duration{name:GET /products}"),
    step($m; "http_req_duration{name:POST /orders}"),
    step($m; "http_req_duration{name:GET /orders/{id}}"),
    "",
    "| Requests | Requests/s | Failure rate | Checks | Iterations | Dropped iterations |",
    "|---|---|---|---|---|---|",
    "| \($m.http_reqs.values.count | num) | \($m.http_reqs.values.rate | num) | \($m.http_req_failed.values.rate | pct) "
      + "| \($m.checks.values.rate | pct) | \($m.iterations.values.count | num) | \($m.dropped_iterations.values.count // 0 | num) |",
    "",
    "Thresholds: " + ([$m | to_entries[] | select(.value.thresholds != null) | .value.thresholds[] | .ok]
      | if length == 0 then "none" elif all then "all passed ✅" else "\(map(select(. == false)) | length) crossed ❌" end)
' "$file"; then
  echo
  echo "Could not read \`$file\` with jq."
fi
exit 0
