import http from 'k6/http';
import exec from 'k6/execution';
import encoding from 'k6/encoding';
import { Counter } from 'k6/metrics';

// One iteration is one request by a different student. CLIENTS requests are open at the same time.
const e = __ENV;
const n = Number(e.REQUESTS), clients = Number(e.CLIENTS), events = Number(e.EVENTS || 1);
const first = Number(e.FIRST_STUDENT || 10000);
const answers = { 200: new Counter('s200'), 201: new Counter('s201') };
const other = new Counter('other_answers'), registered = new Counter('registered'), waitlisted = new Counter('waitlisted');
const pad = (i) => String(i).padStart(12, '0');

export const options = {
  scenarios: { load: { executor: 'shared-iterations', vus: clients, iterations: n, maxDuration: '3m' } },
  summaryTrendStats: ['min', 'avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max', 'count'],
};

export default function () {
  const i = exec.scenario.iterationInTest;
  const url = e.MODE === 'cancel'
    ? `http://app:8080/api/registrations/00000000-0000-0000-0003-${pad(i)}/cancel`
    : `http://app:8080/api/events/${e.MODE === 'preload' ? '00000000-0000-0000-0001-' + pad(1 + Math.floor(i / 100))
      : e.MODE === 'warmup' ? '00000000-0000-0000-0009-' + pad(0)
      : '00000000-0000-0000-0002-' + pad(i % events)}/registrations`;
  const login = encoding.b64encode(`S-${first + (e.MODE === 'preload' ? i % 100 : i)}:demo-password`);
  const r = http.post(url, null, { headers: { Authorization: `Basic ${login}` }, tags: { name: e.MODE } });
  (answers[r.status] || other).add(1);
  if (r.status === 201) (r.json('status') === 'REGISTERED' ? registered : waitlisted).add(1);
}

export function handleSummary(data) {
  const v = (m, s) => (data.metrics[m] ? data.metrics[m].values[s] : 0);
  const d = data.metrics.http_req_duration.values;
  const out = { requests: v('http_reqs', 'count'), ok: v('s200', 'count') + v('s201', 'count'), other: v('other_answers', 'count'),
    registered: v('registered', 'count'), waitlisted: v('waitlisted', 'count'),
    seconds: data.state.testRunDurationMs / 1000, p95: d['p(95)'], p99: d['p(99)'], med: d.med, avg: d.avg, min: d.min, max: d.max };
  return { stdout: 'RESULT ' + JSON.stringify(out) + '\n' };
}
