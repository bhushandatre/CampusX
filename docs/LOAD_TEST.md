# Load test report

Tool: [k6](https://k6.io) v2.4 (`grafana/k6` Docker image). Script: [`load/campusx.js`](../load/campusx.js).

> **These are sandbox numbers.** Everything (app, MySQL, Redis, Kafka, DynamoDB Local, LocalStack, Jaeger, Prometheus,
> Grafana, Nginx *and* k6 itself) ran on one 4-vCPU / 16 GB Linux VM, with the app capped at `-Xmx384m`.
> Use them to compare runs and to find the bottleneck, not as production capacity. Re-run on your own machine or
> on the EC2 box with the commands below.

Date: 2026-12-20. Data: ~60 listings, 51 test users. Tracing was on (100% sampling, exported to Jaeger).

## 1. 50 students + 1 abuser (default profile)

```bash
docker compose up -d --build
./load/seed-users.sh 51                    # load1..load51@campus.edu, marked verified
docker run --rm --network host -v $PWD/load:/scripts:ro grafana/k6 run /scripts/campusx.js
```

The IP limiter (120/min) has to be raised for this run, because all 50 users come from one IP:
`CAMPUSX_RATE_LIMIT_REQUESTS_PER_MINUTE_PER_IP=1000000`. The **per-user** limit stays at its real value
(burst 60, refill 2/s).

* **students:** ramp to 50 virtual users in 30 s, hold 2 min. Each one opens the feed, searches (some words with typos,
  "calculater", "hedphones"), opens a post and posts something 5% of the time, with 1-3 s of think time between steps.
* **abuser:** one signed-in user sends requests in a tight loop for 30 s.

| Scenario | Requests | Errors | p50 | p90 | p95 | max |
|---|---|---|---|---|---|---|
| students (feed, search, detail, create) | 3,646 | 0 | 6.6 ms | 10.8 ms | **13.0 ms** | 52.6 ms |
| search only (full-text + typo correction) | ~1,200 | 0 | 7.1 ms | 10.8 ms | **12.4 ms** | 52.6 ms |
| abuser | ~25,150 | 25,033 answered **429** | | | | |

The abuser got exactly what the token bucket allows: about 60 (burst) + 2/s × 30 s = 120 successful requests,
then `429 Too Many Requests` with `Retry-After`. The other 50 users saw no errors and no slowdown while it ran:
the limit is per user, so one bad client can't starve everyone else.

## 2. Stress: how far does one box go?

Raise the per-user limit too (`RATE_LIMIT_USER_BURST=100000`, `RATE_LIMIT_USER_RPS=100000`), then:

```bash
docker run --rm --network host -v $PWD/load:/scripts:ro -e PROFILE=stress -e MAX_RPS=400 grafana/k6 run /scripts/campusx.js
```

Open-model load (`ramping-arrival-rate`): requests arrive at a set rate whether or not earlier ones finished,
which is how real traffic behaves. Mix: 40% feed pages, 40% searches, 20% post details. 3 minutes per run.

| Target rate | Achieved | Errors | p50 | p90 | p95 | App CPU | MySQL CPU |
|---|---|---|---|---|---|---|---|
| up to 400 req/s | 264 req/s avg (400 peak) | 0 | 4.5 ms | 12.8 ms | **20.2 ms** | ~130% | ~45% |
| up to 1,000 req/s | 620 req/s avg | 0 (6,670 dropped by k6: all 400 VUs busy) | 41 ms | 526 ms | **694 ms** | ~200% | ~68% |

**Reading it:** up to ~400 req/s the API answers in about 20 ms at p95. Somewhere around **500-600 req/s** it
saturates: latency climbs from milliseconds to hundreds of milliseconds and k6 runs out of virtual users to keep
the arrival rate. There were no errors at any point, so the app slows down gracefully instead of failing.

**What saturated first:** CPU. The app used about 2 of the 4 cores (JSON, JWT checks, tracing spans) and
k6 itself plus MySQL took most of the rest, so this is the VM's limit, not a design limit. Searches were the
slowest requests at the top end (MySQL FULLTEXT on every call; only the plain home feed is cached in Redis).

## What I would do next

1. **Cache popular searches** for 30-60 s in Redis (search is 40% of the load and the slowest call).
2. **Sample traces** in production: 100% sampling costs CPU on every request. `TRACING_SAMPLING=0.1` is already
   the default in `docker-compose.prod.yml`.
3. **Run more app instances** behind a load balancer: the app is stateless (JWT, Redis, outbox with
   `SKIP LOCKED`, ShedLock), so this scales almost linearly until MySQL becomes the limit.
4. **Read replicas** for MySQL after that, and move search to OpenSearch if relevance ranking matters.

## Interview talking points

* Closed model (fixed VUs with think time) answers "how does it feel for N users?"; open model (arrival rate)
  answers "what throughput can it take?" and does not hide slowness (coordinated omission).
* Watch p95/p99, not the average: at 1,000 req/s the average was 210 ms but p95 was 694 ms.
* A per-user token bucket protects everyone else from one client; a per-IP limit alone would also block
  a whole hostel behind one NAT.
