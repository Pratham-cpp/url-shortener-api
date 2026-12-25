// Load test, about one minute. How to run it: docs/load-test.md
//   steady: a fixed 500 redirects per second, plus some link creation and statistics. Shows latency.
//   peak:   50 users redirecting as fast as they can. Shows the maximum throughput.
import http from 'k6/http';
import { check } from 'k6';

const API = __ENV.API || 'http://localhost:8080';
const LINKS = 100;

const steady = (exec, rate) => ({
  executor: 'constant-arrival-rate', exec, rate, duration: '25s', preAllocatedVUs: 50, maxVUs: 200,
});

export const options = {
  scenarios: {
    warmup: { executor: 'constant-vus', exec: 'redirect', vus: 20, duration: '10s' }, // JIT compiler
    redirects: { ...steady('redirect', 500), startTime: '10s' },
    creates: { ...steady('create', 10), startTime: '10s' },
    stats: { ...steady('stats', 10), startTime: '10s' },
    peak: { executor: 'constant-vus', exec: 'redirect', vus: 50, duration: '20s', startTime: '37s' },
  },
  // Naming a scenario here is what makes k6 print its numbers separately.
  thresholds: {
    'http_req_duration{scenario:redirects}': ['p(95)<100'],
    'http_req_duration{scenario:creates}': ['p(95)<300'],
    'http_req_duration{scenario:stats}': ['p(95)<300'],
    'http_req_duration{scenario:peak}': ['p(95)<500'],
    'http_reqs{scenario:redirects}': ['count>0'],
    'http_reqs{scenario:peak}': ['count>0'],
    checks: ['rate>0.999'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

const json = (token) => ({
  headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) },
});

export function setup() {
  const user = JSON.stringify({ email: `load-${Date.now()}@example.com`, password: 'load-test-password' });
  http.post(`${API}/api/v1/auth/signup`, user, json());
  const token = http.post(`${API}/api/v1/auth/login`, user, json()).json('accessToken');
  const links = [];
  for (let i = 0; i < LINKS; i++) {
    const link = http.post(`${API}/api/v1/links`, JSON.stringify({ url: `https://example.com/${i}` }), json(token));
    if (link.status !== 201) throw new Error(`setup failed: ${link.status} ${link.body}`);
    links.push({ id: link.json('id'), code: link.json('shortCode') });
  }
  return { token, links };
}

const pick = (list) => list[Math.floor(Math.random() * list.length)];

export function redirect({ links }) {
  const res = http.get(`${API}/${pick(links).code}`, { redirects: 0, tags: { name: 'redirect' } });
  check(res, { 'redirect is 302': (r) => r.status === 302 });
}

export function create({ token }) {
  const res = http.post(`${API}/api/v1/links`, JSON.stringify({ url: 'https://example.com/new' }), json(token));
  check(res, { 'create is 201': (r) => r.status === 201 });
}

export function stats({ token, links }) {
  const res = http.get(`${API}/api/v1/links/${pick(links).id}/stats`, { ...json(token), tags: { name: 'stats' } });
  check(res, { 'stats is 200': (r) => r.status === 200 });
}
