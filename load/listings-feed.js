// k6 load test for GET /listings (stretch goal in the spec).
// Run:  TOKEN=<access token> k6 run load/listings-feed.js
// size=20 hits the Redis home-feed cache; size=19 runs the same query against MySQL every time.
// Start the app with CAMPUSX_RATE_LIMIT_REQUESTS_PER_MINUTE_PER_IP=1000000 or the IP limiter returns 429.
import http from 'k6/http';
import { check } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const SIZE = __ENV.SIZE || '20';

export const options = {
  vus: 8,
  duration: '30s',
  thresholds: { http_req_duration: ['p(95)<200'] },
};

export default function () {
  const res = http.get(`${BASE}/api/v1/listings?type=SALE&size=${SIZE}`, {
    headers: { Authorization: `Bearer ${__ENV.TOKEN}` },
  });
  check(res, { 'status 200': (r) => r.status === 200 });
}
