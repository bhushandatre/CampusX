# CampusX

A campus **lost-and-found and buy/sell** app: a production-style Java backend plus a mobile-first web app.
Students sign up with their campus email, post lost/found items or things to sell (with photos), claim or reserve
them safely under concurrency, chat one-to-one about a listing, and get notified asynchronously.

![CampusX on a phone](docs/screenshots/mobile.png)

**Web app:** React 19 · TypeScript · Vite · Tailwind CSS · TanStack Query, served by Nginx (which also proxies `/api`).
Works on phones (bottom tab bar, installable to the home screen) and desktop (side rail).

**Backend stack:** Java 21 · Spring Boot 4.2 · Spring Security + JWT · MySQL 8 + Flyway · Redis 7 · Kafka 4 (KRaft) ·
DynamoDB · S3 (pre-signed URLs) · MapStruct · JUnit 5, Mockito, Testcontainers · Docker Compose · GitHub Actions · AWS EC2

## Before go-live checklist

Things to set once the app build is finished (all go in `.env`, never in Git):

- [ ] **`SERPAPI_KEY`**: turns on live online prices in "Compare online". Sign up at [serpapi.com](https://serpapi.com),
  copy the key from the dashboard, add `SERPAPI_KEY=yourkey` to `.env` and run `docker compose up -d`.
  Free plan: 250 searches/month; paid from $25/month for 1,000 ([pricing](https://serpapi.com/pricing)).
  Without it the app shows store search links only (Amazon, Flipkart, Croma, Google Shopping, OLX).
- [ ] **Amazon SES** (`MAIL_*`): real emails in production, see [docs/DEPLOY_AWS.md](docs/DEPLOY_AWS.md) step 4a.
- [ ] **`ADMIN_EMAILS`**: your own admin account (default `admin@campus.edu`).

## Architecture

```mermaid
flowchart LR
    client[Browser: React web app] --> nginx[Nginx: static files + /api proxy]
    nginx --> app

    subgraph app[Spring Boot app - modular monolith]
        direction TB
        filters[IP rate-limit filter -> JWT filter]
        modules[auth · listing · claim · media · messaging]
        consumer[notification consumer]
        filters --> modules
    end

    modules -- users, listings, claims<br/>transactions + optimistic locking --> mysql[(MySQL)]
    modules -- cache-aside + rate-limit counters --> redis[(Redis)]
    modules -- events after commit --> kafka[[Kafka<br/>listing.created / listing.claimed / message.sent]]
    kafka --> consumer
    kafka -. after 3 failures .-> dlt[[*.DLT]]
    modules -- messages, conversations --> dynamo[(DynamoDB)]
    consumer -- notifications, idempotent --> dynamo
    modules -- sign PUT/GET URLs --> s3[(S3, private)]
    client -. upload/download image bytes directly .-> s3
```

A claim or message is saved, the HTTP response returns, and only **after the transaction commits** an event goes
to Kafka. The notification consumer writes the alert to DynamoDB, so the request never waits for notifications.

## Run it locally

Prerequisites: Docker, and Java 21 if you want to run the app or tests outside Docker.

```bash
docker compose up -d --build          # web + app + MySQL, Redis, Kafka, Kafka UI, DynamoDB Local, LocalStack S3,
                                      # Mailpit, Prometheus, Grafana
docker compose ps                     # every service healthy after ~1-2 minutes
curl localhost:8080/actuator/health   # {"status":"UP", components: db, redis, kafka, dynamodb ...}
```

* **Web app: http://localhost:3000** (sign up with any `@campus.edu` email, then open the verification link)
* Test inbox (every email the app sends): http://localhost:8025
* Grafana dashboard: http://localhost:3001 (admin/admin), Prometheus: http://localhost:9090
* Moderator: sign up as `admin@campus.edu` (set `ADMIN_EMAILS` to change), then Profile → Moderation queue
* Swagger UI: http://localhost:8080/swagger-ui.html (register, login, then **Authorize** with the access token)
* Kafka UI: http://localhost:8081
* Default campus domain: `campus.edu` (set `CAMPUS_EMAIL_DOMAIN` in `.env`, see `.env.example`)

Developing from the IDE instead: `docker compose up -d mysql redis kafka dynamodb localstack`, then `./mvnw spring-boot:run`,
and for the web app `cd frontend && npm install && npm run dev` (http://localhost:5173, proxies `/api` to :8080).

Tests (needs Docker running, Testcontainers starts real MySQL, Redis, Kafka, DynamoDB Local and LocalStack):

```bash
./mvnw verify        # 91 tests + coverage gate (service layer >= 70% lines)
```

## API

Base path `/api/v1`, JSON, `Authorization: Bearer <token>` on everything except `/auth/**`.
Every error has one shape: `{"code":"LISTING_ALREADY_CLAIMED","message":"...","timestamp":"..."}`.

| Method | Path | Purpose |
|---|---|---|
| POST | /auth/register, /auth/login, /auth/refresh, /auth/logout | Account and tokens (15 min access JWT, 7 day rotating refresh token) |
| POST | /auth/verify-email, /auth/resend-verification | Email verification link (24 h, single use); login is refused until verified |
| POST | /auth/forgot-password, /auth/reset-password | Reset link (30 min, single use); always 202 so emails can't be probed; reset logs out every device |
| PATCH | /users/me | `{"emailAlerts": false}` turns off match emails |
| POST | /listings/{id}/report | Report a post (one per person); 3 reports hide it until a moderator decides |
| GET / POST | /admin/reports, /admin/listings/{id}/moderate | ADMIN only: moderation queue; DISMISS, REMOVE or BAN_OWNER |
| DELETE | /listings/{id}/claim | Withdraw my pending claim request |
| PUT | /listings/{id}/match-reminder | `{"days": 1-30}` email me a match update later; `null` cancels |
| GET | /listings/{id}/price-compare, /price-compare?q= | Online prices (SerpApi Google Shopping, cached 6 h) + store links |
| WS | /ws?token=… | Pushes new chat messages instantly |
| GET | /users/me | Current profile |
| POST / GET | /listings | Create (10/hour/user; `kind` LOST or FOUND required for LOST_FOUND) / search: type, kind, categoryId, minPrice, maxPrice, status, q, page, size ≤ 50 |
| GET / PATCH | /listings/{id} | Detail (cached) / edit own listing with `version` (409 if stale) |
| POST | /listings/{id}/close | Close own listing |
| POST | /listings/{id}/images/upload-url | Pre-signed S3 PUT URL (JPEG/PNG, ≤ 2 MB, ≤ 3 per listing) |
| POST | /listings/{id}/claim | Reserve a sale item (exactly one winner, others 409), or send a claim request for a found item with `{"answer"}` to the finder's question |
| GET | /listings/{id}/claims | Finder only: all claim requests with answers |
| POST | /listings/{id}/claims/{claimId}/approve, /reject | Finder decides; approving one rejects the other pending requests |
| POST | /listings/{id}/messages | Message the owner (owner replies with `recipientId`) |
| GET | /conversations, /conversations/{id}/messages | My chats / messages by cursor |
| GET / POST | /notifications, /notifications/{createdAt}/read | My notifications / mark read |
| GET | /listings/{id}/claim | Owner: who took it. Anyone else: their own request and its status |
| GET | /listings/{id}/matches | Possible matches for my LOST or FOUND post, best first (owner only) |
| GET | /categories | Seeded categories |
| GET | /actuator/health | DB, Redis, Kafka, DynamoDB status |

## Design decisions and trade-offs

| Topic | Choice | Alternative |
|---|---|---|
| Claim verification | Found items are claimed by request: the finder can set a secret question ("Which sticker is on it?"), reads each answer and approves one; the rest are rejected and everyone is alerted through Kafka (`claim.updated`). Sale items stay first come, first served. | Instant first-tap claims (old flow): fast, but a stranger could take someone's ID card. |
| Double claims | JPA `@Version` optimistic locking, 409 for the loser, `UNIQUE(claims.listing_id)` as backstop. Proven by a 50-thread test: 1 × 201, 49 × 409. For found items the schema allows many requests but only one APPROVED row per listing (unique generated column, MySQL's stand-in for a partial index). | Pessimistic `SELECT ... FOR UPDATE`: better when conflicts are frequent, but holds row locks and queues requests. |
| Cache | Cache-aside in Redis: `listing:{id}` (10 min), `listings:recent:{type}` (60 s). Evicted **after commit** on edit/close/claim/create. | Write-through: always warm, but writes data that may never be read and is harder to keep correct on rollback. |
| Rate limiting | Fixed window, atomic `INCR` + `EXPIRE` in one Lua script; in-memory `ConcurrentHashMap` fallback if Redis is down. | Sliding-window log (sorted set) or token bucket: no 2× burst at window edges, more memory/CPU. |
| Events | **Transactional outbox**: a `BEFORE_COMMIT` listener inserts the event row in the same MySQL transaction; `OutboxRelay` publishes rows (`FOR UPDATE SKIP LOCKED`, safe with many instances) with `acks=all` + idempotence, then marks them sent. No event is lost if the app crashes after commit. | Debezium CDC on the binlog: no polling, but another moving part. Plain after-commit send (the old design) loses events on a crash. |
| Emails | Also events (`email.requested`): written to the outbox with the change that causes them, sent by a `campusx-mailer` consumer, de-duplicated with Redis `SET NX` on the event id, retried then dead-lettered. Mailpit locally, Amazon SES in production. Only 95%+ matches and user-set reminders are emailed. | Sending SMTP inside the request: slow, and a mail outage would fail sign-ups. |
| Realtime chat | Raw WebSocket at `/ws` (JWT checked at the handshake). Every instance consumes `message.sent` in its **own** consumer group (broadcast) and pushes to the sockets it holds. Polling stays as a slow fallback. | STOMP + a broker relay, Redis pub/sub, or API Gateway WebSockets. |
| Scheduled jobs | Auto-close after 30 days (nightly) and match reminders (every minute) use **ShedLock** (row lock in MySQL) so only one instance runs each job. | Quartz cluster mode; Kubernetes CronJobs. |
| Moderation | Report once per person (unique key); 3 open reports auto-hide a post; moderators dismiss, remove or ban (ban also revokes refresh tokens). | Pre-moderating every post: safer, but slow and needs moderators online. |
| Price comparison | `PriceProvider` interface; SerpApi Google Shopping (India) when `SERPAPI_KEY` is set, results cached in Redis 6 h, 20 lookups/user/hour, 3 s/8 s timeouts. Store search links always work. | Retailer affiliate APIs (Amazon PA-API, Flipkart) need approved affiliate accounts. |
| Observability | Micrometer → `/actuator/prometheus` → Prometheus → provisioned Grafana dashboard (RPS, p95, errors, outbox backlog, consumer lag, sockets, emails, moderation). | CloudWatch metrics via the agent (production on EC2 already ships logs there). |
| Consumer | At-least-once; idempotent because the notification key is derived from the event id (conditional put). 3 attempts, then `<topic>.DLT`. | Exactly-once Kafka transactions: heavier and only covers Kafka-to-Kafka. |
| Messages / notifications | DynamoDB, keyed for the only read pattern (by conversation, by user, newest first), cursor pagination. A third table `campusx_conversations` (PK userId) serves "my conversations". | MySQL with indexes works at this scale; DynamoDB scales writes without sharding and matches the JD. |
| Images | Bytes go client ↔ S3 via pre-signed URLs; type and size are part of the signature. Private bucket. | Upload through the API: simpler client, but the server pays memory and bandwidth for every file. |
| Search | Specification-built `WHERE` with `LIKE` for keywords; index `(status, type, created_at)` for the feed. FULLTEXT index is in place for `MATCH ... AGAINST`. | Elasticsearch/OpenSearch for relevance ranking at large scale. |
| Auth | Stateless HS256 JWT (15 min), refresh tokens stored as SHA-256 hashes and rotated on use. | Server sessions: easy revocation, but sticky state across instances. |
| Lost/found matching | Kafka consumer (group `campusx-matcher`) on `listing.created` scores the new post against OPEN posts of the opposite kind from the last 14 days: category 35, keyword overlap 45, place 10, time 10; ≥ 50 and ≥ 1 shared word is a match. Top 3 are saved in `listing_matches` (unique pair) and both owners get a POSSIBLE_MATCH alert. Async so posting stays fast. | Synchronous matching in the create request (slower posts), or Elasticsearch `more_like_this` / embeddings for synonyms ("specs" vs "glasses"). |
| Local S3 | LocalStack 4.9 (community, pinned). MinIO no longer publishes images on Docker Hub. | MinIO from `quay.io/minio/minio` works too, with the same endpoint override. |

## Cache latency (GET /listings home feed)

Measured on the full Docker Compose stack, 600 listings, 8 concurrent clients, 2,000 requests per run, with
a small Python client (JWT auth and JSON on every call). `size=20` is served from Redis; `size=19` runs the same
query against MySQL every time.

| | p50 | p95 |
|---|---|---|
| MySQL (no cache) | 17.0 ms | 31.5 ms |
| Redis cache-aside | 12.6 ms | 22.7 ms |

About **28% lower p95** even on a tiny table where MySQL keeps everything in memory; the gap grows with data size
and filters. Re-measure with k6 on your own machine: `load/listings-feed.js`.

## Scaling to 100× users: what breaks first

1. MySQL reads: add read replicas and lean harder on the cache; move to RDS.
2. Kafka throughput: more partitions and consumer instances; move to MSK.
3. The single EC2 box: run the app stateless behind a load balancer (it already is stateless).
4. Split notifications into their own service; the package boundaries already allow it.

## Web app

| Screen | What it does |
|---|---|
| Sign up / sign in | Campus-email accounts; tokens kept in local storage, access token refreshed automatically on 401 |
| Browse | Search as you type, Lost & found / For sale tabs, category chips, "available only" toggle, load more |
| Listing | Photo carousel, price, location, seller; Claim / Reserve button (409 shown as "someone got there first"); owner can edit, close, add photos and see who claimed |
| Post | Type picker, up to 3 photos uploaded straight to S3 with pre-signed URLs, validation messages from the API |
| Messages | Conversation list with names and listing titles; chat polls every 3 s |
| Alerts | Claimed / reserved / new message notifications with unread badge (polls every 15 s) |
| Profile | Your details and your listings |

Code: `frontend/src` (`api.ts` is the typed API client, `pages/` one file per screen).

![Desktop](docs/screenshots/desktop.png)

## Lost and found matching

Post "I lost something" or "I found something". When a new post looks like one of the opposite kind,
both people get a 🔎 alert, and the owner's listing page shows **Possible matches** with the reasons.
Scoring lives in `MatchScorer` (plain, explainable rules, unit tested); see the design table above.

<img src="docs/screenshots/matching.png" width="300" alt="Possible matches on a lost post">

## Docs

* [docs/MILESTONES.md](docs/MILESTONES.md): what each milestone adds and why, how to run it, interview questions
* [docs/DEPLOY_AWS.md](docs/DEPLOY_AWS.md): Free-Tier-friendly deployment to EC2 with S3, DynamoDB, IAM role, Nginx, CI deploy
