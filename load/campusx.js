// k6 load test for the CampusX API. See docs/LOAD_TEST.md for how to run it and the last results.
//
// PROFILE=students (default) runs two scenarios at the same time:
//   students: up to 50 virtual users browse, search (some with typos), open posts and sometimes post one,
//             with 1-3 s of "think time" between steps, like a real person on a phone.
//   abuser:   one user fires requests as fast as possible, to show the per-user rate limit answering 429.
// PROFILE=stress pushes a rising request rate (feed, search, detail mix, no think time) to find where
//   latency starts to climb. Run it with the per-user limit raised, see docs/LOAD_TEST.md.
import http from 'k6/http'
import { check, sleep } from 'k6'
import { Counter, Trend } from 'k6/metrics'

const BASE = __ENV.BASE_URL || 'http://localhost:8080'
const USERS = Number(__ENV.USERS || 50)
const API = `${BASE}/api/v1`

const rateLimited = new Counter('rate_limited')
const searchTime = new Trend('search_duration', true)

const PROFILE = __ENV.PROFILE || 'students'
const MAX_RPS = Number(__ENV.MAX_RPS || 400)

const studentScenarios = {
  students: {
    executor: 'ramping-vus',
    exec: 'student',
    startVUs: 0,
    stages: [
      { duration: '30s', target: USERS },
      { duration: '2m', target: USERS },
      { duration: '15s', target: 0 },
    ],
  },
  abuser: {
    executor: 'constant-vus',
    exec: 'abuser',
    vus: 1,
    duration: '30s',
    startTime: '45s',
  },
}

const stressScenarios = {
  stress: {
    executor: 'ramping-arrival-rate',
    exec: 'stress',
    startRate: 20,
    timeUnit: '1s',
    preAllocatedVUs: 100,
    maxVUs: 400,
    stages: [
      { duration: '1m', target: MAX_RPS / 2 },
      { duration: '1m', target: MAX_RPS },
      { duration: '1m', target: MAX_RPS },
    ],
  },
}

export const options = {
  scenarios: PROFILE === 'stress' ? stressScenarios : studentScenarios,
  thresholds: PROFILE === 'stress'
    ? { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<500'] }
    : {
        'http_req_failed{scenario:students}': ['rate<0.01'],
        'http_req_duration{scenario:students}': ['p(95)<500'],
        'search_duration': ['p(95)<400'],
      },
}

const json = (token) => ({ headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` } })
const words = ['calculator', 'calculater', 'cycle', 'headphones', 'hedphones', 'jacket', 'mathematics', 'id card', 'bottle', 'trimmer', 'book']
const pick = (a) => a[Math.floor(Math.random() * a.length)]

export function setup() {
  const tokens = []
  for (let i = 1; i <= USERS + 1; i++) {
    const r = http.post(`${API}/auth/login`, JSON.stringify({ email: `load${i}@campus.edu`, password: 'password123' }),
      { headers: { 'Content-Type': 'application/json' } })
    if (r.status !== 200) throw new Error(`login load${i} failed: ${r.status}. Run load/seed-users.sh ${USERS + 1} first.`)
    tokens.push(r.json('accessToken'))
  }
  return { tokens }
}

export function student(data) {
  const token = data.tokens[(__VU - 1) % USERS]
  const p = json(token)

  const feed = http.get(`${API}/listings?status=OPEN&page=0&size=20`, p)
  check(feed, { 'feed 200': (r) => r.status === 200 })
  sleep(1 + Math.random() * 2)

  const s = http.get(`${API}/listings?q=${encodeURIComponent(pick(words))}&status=OPEN&size=20`, p)
  searchTime.add(s.timings.duration)
  check(s, { 'search 200': (r) => r.status === 200 })
  sleep(1 + Math.random() * 2)

  const items = feed.status === 200 ? feed.json('content') : []
  if (items && items.length) {
    const d = http.get(`${API}/listings/${pick(items).id}`, p)
    check(d, { 'detail 200': (r) => r.status === 200 })
    sleep(1 + Math.random() * 2)
  }

  if (Math.random() < 0.05) {
    const body = {
      type: 'SALE', title: `Load test item ${__VU}-${__ITER}`, description: 'Posted by the k6 load test, safe to delete.',
      categoryId: 1, price: 100 + Math.floor(Math.random() * 900), locationText: 'Hostel A',
    }
    const c = http.post(`${API}/listings`, JSON.stringify(body), p)
    check(c, { 'create 201': (r) => r.status === 201 })
    sleep(1)
  }
}

export function abuser(data) {
  const r = http.get(`${API}/listings?size=5`, { ...json(data.tokens[USERS]), responseCallback: http.expectedStatuses(200, 429) })
  if (r.status === 429) rateLimited.add(1)
}

export function stress(data) {
  const p = json(data.tokens[Math.floor(Math.random() * USERS)])
  const roll = Math.random()
  let r
  if (roll < 0.4) {
    r = http.get(`${API}/listings?status=OPEN&page=${Math.floor(Math.random() * 3)}&size=20`, p)
  } else if (roll < 0.8) {
    r = http.get(`${API}/listings?q=${encodeURIComponent(pick(words))}&status=OPEN&size=20`, p)
    searchTime.add(r.timings.duration)
  } else {
    r = http.get(`${API}/listings/${1 + Math.floor(Math.random() * 20)}`, { ...p, responseCallback: http.expectedStatuses(200, 404) })
  }
  check(r, { 'ok': (x) => x.status === 200 || x.status === 404 })
}
