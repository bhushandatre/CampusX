# CampusX milestone guide

One section per milestone, matching the git history (`git log --oneline`). Each has: what it adds and why,
the files to read, how to run it with the expected output, and 3 interview questions with pointers to the answer
in your own code. Read the files in the order listed; comments in the code explain each decision.

Test commands need Docker running (Testcontainers starts real MySQL, Redis, Kafka, DynamoDB Local, LocalStack).
Run one class with `./mvnw test -Dtest=ClassName`.

---

## M1 Skeleton: project, MySQL, Flyway, health, Swagger

**What and why.** A Spring Boot 4.2 app on Java 21 built with Maven. `@SpringBootApplication` turns on component
scanning and auto-configuration: Spring sees the MySQL driver and JPA on the classpath and builds a DataSource and
EntityManager for you. Flyway owns the schema: `V1__init.sql` creates every table once and records it in
`flyway_schema_history`; Hibernate only validates (`ddl-auto: validate`). Actuator gives `/actuator/health`,
springdoc generates the OpenAPI document and Swagger UI. Settings come from env vars with local defaults
(`${DB_URL:jdbc:mysql://localhost:3306/campusx}`), so the same jar runs locally and on AWS.

**Read:** `pom.xml`, `CampusxApplication`, `application.yml`, `db/migration/V1__init.sql`, `config/OpenApiConfig`,
`support/TestcontainersConfig`, `HealthAndDocsTest`.

**Run:**
```bash
docker compose up -d mysql
./mvnw spring-boot:run
curl localhost:8080/actuator/health      # {"status":"UP","components":{"db":{"status":"UP",...
open http://localhost:8080/swagger-ui.html
./mvnw test -Dtest=HealthAndDocsTest     # Tests run: 2, Failures: 0
```

**Interview questions**
1. How does Spring Boot auto-configuration decide to create a DataSource? (Conditional beans: `@ConditionalOnClass`, `@ConditionalOnMissingBean`; your own bean wins.)
2. Why Flyway instead of `ddl-auto=update`? (Versioned, reviewable, repeatable migrations; `update` never drops or renames and differs per environment.)
3. What is dependency injection and why constructor injection? (Spring creates and wires beans; constructor injection makes dependencies explicit, final and easy to pass mocks to in unit tests.)

---

## M2 Auth: campus domain, BCrypt, JWT, refresh tokens, error handler

**What and why.** Registration accepts only `@<campus domain>` emails and stores a BCrypt hash. Login returns a
15-minute JWT access token (signed HS256, carries user id, email, role) and a 7-day refresh token. The refresh token
is random, and only its SHA-256 hash is stored, so a DB leak cannot be replayed. Refresh rotates the token (old one
revoked). `JwtAuthenticationFilter` runs once per request, verifies the token and puts an `AuthUser` in the
`SecurityContext`; security is stateless (no session, no CSRF). One `@RestControllerAdvice` maps every exception to
`{"code","message","timestamp"}`, and security's 401/403 handlers write the same shape.

**Read:** `auth/AuthService`, `auth/JwtService`, `auth/JwtAuthenticationFilter`, `config/SecurityConfig`,
`common/ApiException`, `common/GlobalExceptionHandler`, tests `JwtServiceTest`, `AuthServiceTest`, `AuthApiTest`.

**Run:**
```bash
curl -XPOST localhost:8080/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"riya@campus.edu","password":"password123","name":"Riya"}'          # 201
curl -XPOST localhost:8080/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"riya@gmail.com","password":"password123","name":"Riya"}'           # 400 EMAIL_DOMAIN_NOT_ALLOWED
curl -XPOST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"riya@campus.edu","password":"password123"}'                          # {"accessToken":"eyJ...","refreshToken":"...","expiresIn":900}
./mvnw test -Dtest='JwtServiceTest,AuthServiceTest,AuthApiTest'                      # 17 tests, 0 failures
```

**Interview questions**
1. Checked vs unchecked exceptions, and how your global error handler works. (`ApiException extends RuntimeException`: no `throws` clutter, and `@Transactional` rolls back on unchecked by default; the advice picks the most specific `@ExceptionHandler`.)
2. Why can't you revoke a JWT, and how does your design cope? (Stateless, valid until expiry; keep it short-lived, revoke the stored refresh token instead.)
3. Why BCrypt and not SHA-256 for passwords, yet SHA-256 for refresh tokens? (Passwords are low-entropy so need a slow salted hash; refresh tokens are 256 random bits, a fast hash is enough.)

---

## M3 Listings: CRUD, status machine, search, pagination, MapStruct

**What and why.** A listing is `LOST_FOUND` or `SALE` (price required and > 0). Status moves
OPEN → RESERVED/CLAIMED → CLOSED and never backwards; the allowed moves live in `ListingStatus.canMoveTo` so the
rule is in one testable place, and the entity only changes status through methods. Only the owner may edit or
close (403). PATCH carries the `version` the client saw, so editing a changed listing returns 409 instead of
silently overwriting. Search builds a `WHERE` clause from whichever filters were sent (JPA Specifications), is
paginated (`size` ≤ 50, else 400) and sorted newest first; `@EntityGraph` fetches owner and category in one query
(no N+1). MapStruct generates the entity → DTO mapper at compile time; entities never leave the service layer.

**Read:** `listing/Listing`, `ListingStatus`, `ListingService`, `ListingSpecifications`, `ListingRepository`,
`ListingMapper` (then `target/generated-sources/annotations/.../ListingMapperImpl.java`), `ListingController`,
tests `ListingStatusTest`, `ListingServiceTest`, `ListingRepositoryTest`, `ListingApiTest`.

**Run:**
```bash
TOKEN=<accessToken from login>
curl -XPOST localhost:8080/api/v1/listings -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"type":"SALE","title":"Hero cycle","description":"Blue","categoryId":3,"price":2500}'   # 201, "status":"OPEN","version":0
curl "localhost:8080/api/v1/listings?type=SALE&maxPrice=3000&q=cycle&page=0&size=20" -H "Authorization: Bearer $TOKEN"
./mvnw test -Dtest='Listing*'          # 30 tests
```

**Interview questions**
1. Design a REST API for listings: status codes, pagination, validation. (201 + body on create, 400 field errors, 403 not owner, 404, 409 stale version; page/size with a cap; Bean Validation on DTOs, cross-field rules in the service.)
2. Write the search query with filters; which index makes it fast? (`WHERE status=? AND type=? ORDER BY created_at DESC` uses `(status, type, created_at)`; leading `%` in LIKE cannot use a B-tree index, hence the FULLTEXT index for the upgrade.)
3. What is the N+1 problem and how did you avoid it? (Lazy relations loaded per row; `@EntityGraph`/join fetch loads them in the same query.)

---

## M4 Claims and concurrency

**What and why.** `POST /listings/{id}/claim` claims a found item or reserves a sale item. When two users race,
both read version N, both try `UPDATE ... SET version=N+1 WHERE id=? AND version=N`; MySQL serialises the two
UPDATEs on the row lock, the second matches 0 rows, Hibernate throws an optimistic-lock exception and we return
409 `LISTING_ALREADY_CLAIMED`. `UNIQUE(claims.listing_id)` is the database backstop. The proof test registers 50
users, parks 50 threads on a `CountDownLatch`, releases them at once over real HTTP and asserts exactly one 201 and
49 × 409.

**Read:** `claim/ClaimService` (the comment walks through the race), `listing/Listing` (`@Version`),
`ClaimConcurrencyTest`, `ClaimApiTest`, and `ListingRepositoryTest.staleCopyFailsWithOptimisticLockException`.

**Run:**
```bash
./mvnw test -Dtest=ClaimConcurrencyTest    # Tests run: 1, Failures: 0  (1 created, 49 conflicts)
```

**Interview questions**
1. How do you stop two users claiming the same item? Optimistic vs pessimistic locking. (Version column vs `SELECT ... FOR UPDATE`; optimistic for rare conflicts and short requests, pessimistic for hot rows where retries are costly.)
2. What isolation level does MySQL use by default, and does it matter here? (REPEATABLE READ; the version check works regardless because the UPDATE re-checks the current row.)
3. How does your test make 50 requests truly simultaneous? (`ExecutorService` with 50 threads, a "ready" latch so all threads are waiting, then one "go" latch releases them together.)

---

## M5 Redis: cache-aside and rate limiting

**What and why.** Listing detail is cached at `listing:{id}` (10 min TTL) and the home feed (first page, no
filters except type) at `listings:recent:{type}` (60 s). Reads try Redis, fall back to MySQL and fill the cache
(cache-aside). Writes delete the keys **after the transaction commits**, so a concurrent reader cannot re-cache the
old row before the commit. Rate limits: 100 requests/min per IP (servlet filter, before security) and 10 new
listings/hour per user. Each uses one Redis counter with `INCR` and `EXPIRE` run atomically in a Lua script. If
Redis is down, the limiter falls back to a per-instance `ConcurrentHashMap` and the cache acts as a miss.

**Read:** `listing/ListingCache`, `ListingService.get/search`, `common/RateLimiter`, `common/IpRateLimitFilter`,
tests `RateLimiterTest`, `IpRateLimitFilterTest`, `CacheAndRateLimitApiTest`.

**Run:**
```bash
docker compose up -d redis
curl localhost:8080/api/v1/listings/1 -H "Authorization: Bearer $TOKEN"
docker compose exec redis redis-cli TTL listing:1           # ~600
docker compose exec redis redis-cli KEYS 'rl:*'             # rl:ip:..., rl:user:1:listings
./mvnw test -Dtest='RateLimiterTest,IpRateLimitFilterTest,CacheAndRateLimitApiTest'
```

**Interview questions**
1. Cache-aside vs write-through; how do you avoid stale cache? (Delete on write after commit, TTL as safety net; write-through keeps it warm but caches unread data.)
2. HashMap vs ConcurrentHashMap; how HashMap handles collisions. (HashMap is not thread-safe; ConcurrentHashMap locks per bin and `compute()` is atomic per key; collisions chain in a bucket list that becomes a red-black tree past 8 entries.)
3. Fixed window vs sliding window rate limiting. (Fixed allows 2× burst across the boundary; sliding log/token bucket smooths it at more cost.)

---

## M6 Kafka: events after commit, consumer, retries, dead-letter topic

**What and why.** Services publish plain Spring events; `EventPublisher` forwards them to Kafka with
`@TransactionalEventListener(phase = AFTER_COMMIT)`, so a rolled-back claim is never announced. Producers use
`acks=all` and idempotence. Topics have 3 partitions, keyed by listingId / conversationId so events for one listing
stay in order. `NotificationConsumer` (group `campusx-notifications`) turns `listing.claimed` and `message.sent` into
notifications. On failure the record is retried (3 attempts total) and then sent to `<topic>.DLT`, where a separate
listener logs it for manual replay. Delivery is at-least-once, so the consumer is idempotent (see M7).

**Read:** `events/*`, `config/KafkaConfig`, `notification/NotificationConsumer`, `NotificationService`,
`config/KafkaHealthIndicator`, tests `NotificationPipelineTest`, `EndToEndFlowTest`.

**Run:**
```bash
docker compose up -d kafka kafka-ui
# claim a listing as another user, then:
open http://localhost:8081              # Kafka UI: topic listing.claimed has your event
./mvnw test -Dtest='NotificationPipelineTest,EndToEndFlowTest'
# poison message test logs: DEAD LETTER topic=listing.claimed.DLT ... value=this is not json
```

**Interview questions**
1. Partitions and consumer groups: how many consumers can work in parallel? (One partition goes to one consumer per group; max parallelism = partitions; ordering only within a partition.)
2. At-least-once delivery and idempotent consumers. (Offset committed after processing, so a crash replays; dedupe by a key derived from the event id.)
3. Why publish after commit, and what is the transactional outbox? (Avoid announcing rolled-back data; outbox writes the event in the same DB transaction and a relay publishes it, closing the crash-after-commit gap.)

---

## M7 DynamoDB: messages and notifications

**What and why.** High-volume, append-only data read by one key goes to DynamoDB (on-demand). Messages:
PK `conversationId` = `listingId#smallerUserId#largerUserId`, SK `sentAt` (ISO time + random suffix). Conversations:
PK `userId`, SK `conversationId` (needed for "my conversations"; this third table is a deliberate addition to the
spec). Notifications: PK `userId`, SK `createdAt` = `<event time>_<eventId>`; a conditional put
(`attribute_not_exists`) makes replays harmless. All lists are one `Query`, newest first, with cursor pagination
via `ExclusiveStartKey`. Only the two participants (encoded in the id) can read a conversation.

**Read:** `messaging/ConversationId`, `MessageRepository`, `MessageService`, `notification/NotificationRepository`,
`config/AwsConfig`, `config/LocalAwsInitializer`, tests `ConversationIdTest`, `MessagingApiTest`.

**Run:**
```bash
docker compose up -d dynamodb
curl -XPOST localhost:8080/api/v1/listings/1/messages -H "Authorization: Bearer $BUYER" \
  -H 'Content-Type: application/json' -d '{"body":"Is it available?"}'      # {"conversationId":"1#1#2",...}
curl "localhost:8080/api/v1/conversations/1%232%231/messages?limit=20" -H "Authorization: Bearer $OWNER"
curl localhost:8080/api/v1/notifications -H "Authorization: Bearer $OWNER"   # NEW_MESSAGE within a second
./mvnw test -Dtest='ConversationIdTest,MessagingApiTest'
```

**Interview questions**
1. Why DynamoDB for messages, and how did you choose the keys? (Single access pattern per table, partition key = what you query by, sort key = order; no joins needed; scales writes.)
2. Cursor vs offset pagination. (Cursor is stable under inserts and O(page) in DynamoDB; OFFSET scans skipped rows and shifts as data arrives.)
3. What is a hot partition and could your design hit one? (One key taking most traffic; a very busy conversation or user could, mitigated by DynamoDB adaptive capacity or write sharding.)

---

## M8 Images: S3 pre-signed URLs

**What and why.** The client asks for an upload URL with the file's type and size. The server checks owner,
JPEG/PNG, ≤ 2 MB, ≤ 3 images, reserves a key `listings/{id}/{uuid}.png`, and signs a 10-minute PUT URL with the
content type and length inside the signature. The client uploads straight to S3, so file bytes never touch the
server. The bucket is private; listing detail returns 60-minute signed GET URLs, generated in parallel with
`CompletableFuture.allOf` on the bounded `appExecutor`. Locally S3 is LocalStack; the presigner uses a "public"
endpoint because the browser must reach the URL.

**Read:** `media/ImageService`, `config/AwsConfig`, `config/AsyncConfig`, `ImageApiTest`.

**Run:**
```bash
docker compose up -d localstack
curl -XPOST localhost:8080/api/v1/listings/1/images/upload-url -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"contentType":"image/png","contentLength":12345}'
curl -XPUT -H 'Content-Type: image/png' --data-binary @photo.png "<uploadUrl>"   # 200 from S3
./mvnw test -Dtest=ImageApiTest      # uploads to LocalStack and downloads the same bytes
```

**Interview questions**
1. Why pre-signed URLs instead of uploading through the API? (No server memory/bandwidth per file, S3 scales uploads, the signature limits key, type, size and time.)
2. `@Async`, thread pools, virtual threads, CompletableFuture: when each? (See `AsyncConfig` comment.)
3. Why a bounded queue and CallerRunsPolicy? (Unbounded queues hide overload until OOM; CallerRunsPolicy applies back-pressure.)

---

## M9 Docker and CI

**What and why.** Multi-stage `Dockerfile`: a Maven stage builds the jar (dependencies cached in their own layer),
a slim JRE 21 Alpine stage runs it as a non-root user with a `HEALTHCHECK` on `/actuator/health`. `docker compose up`
starts the app plus MySQL, Redis, Kafka, Kafka UI, DynamoDB Local and LocalStack, with health-gated startup order.
GitHub Actions runs `./mvnw verify` (all Testcontainers tests + JaCoCo gate: service-layer line coverage ≥ 70%,
currently about 97%) on every push and PR, then on `main` pushes the image to GitHub Container Registry and,
once enabled, deploys over SSH.

**Read:** `Dockerfile`, `docker-compose.yml`, `.github/workflows/ci.yml`, the JaCoCo plugin in `pom.xml`.

**Run:**
```bash
docker compose up -d --build && docker compose ps   # all healthy
./mvnw verify                                       # BUILD SUCCESS, report in target/site/jacoco/index.html
```

**Interview questions**
1. Why a multi-stage build? (Small image without JDK/Maven/source: faster pulls, smaller attack surface.)
2. Why run tests against real containers instead of H2? (Same SQL dialect, Flyway scripts, FULLTEXT, locking behaviour; H2 hides bugs.)
3. What does your CI pipeline guarantee before deploy? (Tests and coverage pass, image builds, deploy only from main.)

---

## M10 AWS

**What and why.** One EC2 instance runs `docker-compose.prod.yml` (Nginx, app, MySQL, Redis, Kafka) with memory caps
and a 2 GB swap file; DynamoDB and S3 are real AWS services; an IAM role (no access keys) grants exactly the
tables, bucket prefix and log group needed; Docker's `awslogs` driver ships logs to CloudWatch; a $1 budget alert
guards cost. Step-by-step in [DEPLOY_AWS.md](DEPLOY_AWS.md).

**Interview questions**
1. How did you deploy on AWS, and why an IAM role instead of keys? (Instance profile, short-lived rotating credentials, least privilege, nothing to leak.)
2. What would you change for production scale? (RDS, ElastiCache, MSK, ALB + several app instances, SSM instead of SSH.)
3. Scale to 100× users: what breaks first? (DB reads → replicas + cache, Kafka partitions, move to managed services, split notifications into a service.)

---

## Extra: lost and found matching

**What and why.** A lost post is only useful if the finder sees it. Each LOST_FOUND post now has a `kind`
(LOST or FOUND, Flyway V2 adds the column and backfills it). The `listing.created` event already existed, so a
second consumer group (`campusx-matcher`) reads it without touching the notification consumer: Kafka gives each
group its own offsets. `MatchScorer` gives 0 to 100 points (same category 35, shared keywords 45 using the overlap
coefficient, same place 10, posted close together 10) and needs at least one shared word. The top 3 pairs above 50
are stored in `listing_matches` with `UNIQUE(lost_listing_id, found_listing_id)` so a redelivered event cannot create
duplicates, and the notification key `eventId-listingId` keeps alerts idempotent too.

**Run:**
```bash
./mvnw test -Dtest='Match*'
# post a LOST item, then a FOUND one with similar words, then:
curl -H "Authorization: Bearer $TOKEN" localhost:8080/api/v1/listings/1/matches
```

**Interview questions**
1. Why a separate consumer group instead of calling the matcher from the notification consumer? (Independent offsets, scaling and failures; one slow consumer does not delay the other.)
2. How do you stop duplicate matches when Kafka redelivers? (Unique pair constraint plus an exists check, and deterministic notification keys: at-least-once delivery, idempotent effects.)
3. How would you make matching smarter? (TF-IDF so rare words like "fx-991ex" count more, embeddings for synonyms, image similarity, and user feedback on which matches were right.)

---

## Extra: claim verification and finder approval

**What and why.** First-tap claiming let anyone take a found ID card. Now a FOUND post can carry a secret question;
claiming sends a request with an answer, the listing stays OPEN, and the finder approves one request (the item becomes
CLAIMED and other pending requests are rejected) or rejects them one by one. Sale reservations are unchanged.
Flyway V3 replaces `UNIQUE(listing_id)` on `claims` with `UNIQUE(listing_id, claimant_id)` plus a generated column
`approved_listing_id` (listing_id only when status is APPROVED) with its own UNIQUE index, so the database still
guarantees one winner. Alerts go through a new `claim.updated` topic (REQUESTED to the finder, APPROVED/REJECTED to claimants).

**Run:**
```bash
./mvnw test -Dtest='Claim*'
```

**Interview questions**
1. How do you allow many requests but only one approval per listing in MySQL? (No partial indexes: a generated column that is NULL unless APPROVED, with a UNIQUE index; NULLs never collide. In PostgreSQL: `CREATE UNIQUE INDEX ... WHERE status = 'APPROVED'`.)
2. What if the finder taps Approve on two requests from two tabs? (Both bump the listing version; the second UPDATE matches 0 rows, optimistic lock failure, 409; the unique index is the backstop.)
3. Why model claims as a state machine (PENDING, APPROVED, REJECTED)? (Explicit legal transitions, an audit trail with decided_at, and simple rules like "only PENDING can be decided".)

---

## Extra: launch-ready batch

**What and why.** Everything a real campus launch needs, each with a backend pattern worth explaining:

| Feature | Pattern |
|---|---|
| No lost events | Transactional outbox + polling relay with `FOR UPDATE SKIP LOCKED` (V4) |
| Email verification, forgot password | Hashed single-use tokens (V5), emails as outbox events, no account probing (always 202) |
| Report + moderation | Unique report per person, auto-hide at 3, ADMIN-only `/api/v1/admin/**`, ban revokes sessions (V6) |
| Withdraw claim, auto-close after 30 days | Claim state machine (CANCELLED), ShedLock-guarded nightly job |
| Email only for 95%+ matches, "email me in N days" | Threshold in the matcher, per-listing `match_email_at` (V7) + scheduled job |
| Instant chat | WebSocket + broadcast Kafka consumer group per instance |
| Metrics | Micrometer, Prometheus, provisioned Grafana dashboard |
| Compare prices online | Provider interface, Redis cache, per-user rate limit, timeouts and graceful fallback |

**Run:**
```bash
docker compose up -d --build
open http://localhost:8025   # Mailpit: verification and reset emails
open http://localhost:3001   # Grafana: CampusX overview
./mvnw test -Dtest='AccountFlowTest,ModerationApiTest,LifecycleJobsTest,RealtimeChatTest,PriceCompareTest'
```

**Interview questions**
1. What problem does the transactional outbox solve, and what delivery guarantee do you get? (Dual write between DB and Kafka; at-least-once, so consumers must be idempotent.)
2. How do you run a scheduled job exactly once with 3 app instances? (ShedLock row lock, or SKIP LOCKED work sharing; explain lockAtMostFor and clock skew.)
3. How do you push a chat message to a user connected to a different server? (Broadcast consumer group per instance, or Redis pub/sub, or a connection gateway; each instance only writes to the sockets it owns.)

---

## Extra: growth batch (search, trust, deals, push, observability)

**What and why.** The features a campus marketplace needs once people actually use it, each one a backend
pattern you can explain in an interview:

| Feature | Pattern |
|---|---|
| Typo-tolerant full-text search | MySQL FULLTEXT via a Hibernate `FunctionContributor`, vocabulary table + Levenshtein correction (V8) |
| Per-user rate limiting | Redis token bucket in one Lua script, Redis `TIME` as the shared clock, `429` + `Retry-After` |
| Distributed tracing | OpenTelemetry + Jaeger; trace context stored in the outbox row so async work joins the request's trace |
| Image processing | Outbox event → worker: decode, content check (pluggable, Rekognition optional), thumbnail, dHash |
| Image-based matching | Perceptual hash Hamming distance adds to the lost/found match score |
| Ratings and trust score | Only the verified receiver can rate, once; atomic counter update on the user row |
| Make an offer | Offer state machine, `@Version`, unique key on a generated column for "one live offer" |
| Saved searches, wishlist + price drops | Kafka consumers in their own groups, idempotent alerts |
| Push notifications | Web Push with VAPID and RFC 8291 encryption on plain JDK crypto, SSRF-safe endpoint check |
| Audit log | Written in the same transaction as the admin action (`Propagation.MANDATORY`) |
| Hindi + English | Text-as-key dictionary, persisted choice, `<html lang>` |
| Load test | k6 closed and open models, see [LOAD_TEST.md](LOAD_TEST.md) |

Parked for later: **meet-up spots** (see the README's "Later" section).

**Run:**
```bash
docker compose up -d --build
open http://localhost:16686   # Jaeger: service campusx, open a POST /listings/{id}/images/... trace
./mvnw test -Dtest='FullTextSearchTest,RateLimitAndTracingTest,ImagePipelineTest,RatingApiTest,OfferApiTest,SavedSearchApiTest,WatchlistApiTest,PushApiTest'
./load/seed-users.sh 51 && docker run --rm --network host -v $PWD/load:/scripts:ro grafana/k6 run /scripts/campusx.js
```

**Interview questions**
1. Token bucket vs fixed window vs sliding log: which would you pick for an API and why? Why run it as a Lua script,
   and why use Redis `TIME` instead of the app server's clock? (Atomic read-modify-write; one clock for all instances.)
2. How does a trace survive a hop through Kafka, and why did the outbox need its own `traceparent` column?
   (Headers carry W3C trace context; the relay runs later on another thread, so the context must be stored with the event.)
3. Two buyers make offers and the seller accepts one while the other buyer withdraws: what stops a double reserve
   or a lost update? (`@Version` on the offer and listing, `Propagation.MANDATORY` reuse of the claim rules,
   the unique key on the generated `active_listing_id`.)
