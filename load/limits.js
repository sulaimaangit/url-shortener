// One client asks far too often, through Nginx, so both app instances get requests.
// Passes if together they let through no more than one limit allows.
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BURST = 100, PER_SECOND = 50, SECONDS = 10;   // the defaults in application.yaml
const allowed = new Counter('allowed');
const refused = new Counter('refused');

export const options = {
  scenarios: {
    greedy: { executor: 'constant-arrival-rate', rate: 500, timeUnit: '1s', duration: `${SECONDS}s`, preAllocatedVUs: 50, maxVUs: 200 },
  },
  thresholds: {
    checks: ['rate==1'],
    // One second more, because the last answers arrive a little after the end.
    allowed: [`count>=${BURST + PER_SECOND * (SECONDS - 1)}`, `count<=${BURST + PER_SECOND * (SECONDS + 1)}`],
  },
};

// Which instances answer, to show that the limit is really shared.
export function setup() {
  const answers = [1, 2, 3, 4].map(() => http.get(`${__ENV.TARGET}/no-such-link`));
  return [...new Set(answers.map((r) => r.headers['X-Served-By']))];
}

export default function () {
  // Each request claims to come from somewhere else, which must not help.
  const answer = http.get(`${__ENV.TARGET}/no-such-link`, {
    headers: { 'X-Forwarded-For': `203.0.113.${Math.floor(Math.random() * 255)}` },
  });
  check(answer, {
    'allowed or refused': (r) => r.status === 404 || r.status === 429,
    'refusal says when to come back': (r) => r.status !== 429 || Number(r.headers['Retry-After']) >= 1,
  });
  (answer.status === 404 ? allowed : refused).add(1);
}

export function handleSummary({ metrics, setup_data }) {
  const passed = setup_data.length === 2 && Object.values(metrics).every((m) => Object.values(m.thresholds || {}).every((t) => t.ok));
  return {
    stdout: `RESULT limits instances=${setup_data.length} sent=${metrics.http_reqs.values.count} allowed=${metrics.allowed.values.count} `
      + `refused=${metrics.refused.values.count} expected_at_most=${BURST + PER_SECOND * (SECONDS + 1)} ${passed ? 'PASSED' : 'FAILED'}\n`,
  };
}
