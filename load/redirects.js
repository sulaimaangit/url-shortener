// Redirects for 1,000 different links. MODE=rate sends a fixed number per second and shows
// the delay. MODE=max sends as fast as 100 users can and shows the throughput.
import http from 'k6/http';
import { check } from 'k6';

const TARGET = __ENV.TARGET;
const LINKS = 1000;

const modes = {
  rate: { executor: 'constant-arrival-rate', rate: Number(__ENV.RATE || 1000), timeUnit: '1s', duration: '20s', preAllocatedVUs: 100, maxVUs: 500 },
  max: { executor: 'constant-vus', vus: 100, duration: '20s' },
};

export const options = {
  scenarios: { redirects: modes[__ENV.MODE || 'rate'] },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  thresholds: { checks: ['rate==1'] },
};

export default function () {
  const code = `load-${Math.floor(Math.random() * LINKS)}`;
  const answer = http.get(`${TARGET}/${code}`, { redirects: 0, tags: { name: 'redirect' } });
  check(answer, { 'redirected': (r) => r.status === 302 });
}

export function handleSummary({ metrics }) {
  const ms = (name) => metrics.http_req_duration.values[name].toFixed(1);
  const failed = metrics.checks.values.fails;
  return {
    stdout: `RESULT ${__ENV.LABEL} mode=${__ENV.MODE} rps=${metrics.http_reqs.values.rate.toFixed(0)} `
      + `median=${ms('med')}ms p95=${ms('p(95)')}ms p99=${ms('p(99)')}ms max=${ms('max')}ms `
      + `requests=${metrics.http_reqs.values.count} failed=${failed} `
      + `not_sent=${metrics.dropped_iterations ? metrics.dropped_iterations.values.count : 0}\n`,
  };
}
