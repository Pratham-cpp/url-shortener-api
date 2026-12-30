# URL shortener API

Spring Boot backend for a URL shortener with click analytics and a text to SQL question box.

| Repository | Contents |
|---|---|
| **url-shortener-api** (this one) | REST API, redirects, statistics, text to SQL |
| [rate-limiter](https://github.com/Pratham-cpp/rate-limiter) | Rate limiting library on Redis |
| [url-shortener-ui](https://github.com/Pratham-cpp/url-shortener-ui) | Next.js frontend |

**Still open:** the rate limiting library is written but not connected yet, so nothing is rate limited.

## Architecture

```mermaid
flowchart LR
    visitor([Visitor]) -->|GET /abc| redirect
    owner([Link owner]) --> ui[Next.js UI<br/>Vercel]
    ui -->|/api/v1, JWT| rest

    subgraph api [Spring Boot API]
        redirect[Redirect]
        rest[Auth, links, statistics]
        ask[Text to SQL] --> guard[SQL guard]
        queue[[Click queue]] --> writer[Batch writer]
        job[Daily rollup]
    end

    ui -->|question| ask
    redirect -->|1. look up| redis[(Redis<br/>cache, rate limits)]
    redirect -->|2. only if not cached| pg[(PostgreSQL)]
    redirect -.->|does not wait| queue
    writer --> pg
    job --> pg
    rest --> pg
    ask -->|question and schema| gemini[Gemini API]
    guard -->|read-only user| pg
```

A redirect needs one Redis lookup and no database write. Everything slow happens elsewhere.

## Run locally

Needs JDK 25 and Docker.

```bash
cp .env.example .env          # then edit the values
docker compose up -d --wait   # PostgreSQL and Redis
./mvnw spring-boot:run
curl localhost:8080/actuator/health
```

Questions (text to SQL) are optional and need a key and a database user, see [the guide](docs/part-9-sql-guard.md#set-it-up-locally).

Run the tests with `./mvnw verify`. They start their own PostgreSQL and Redis containers.

## Design notes

- **Flyway owns the schema.** Hibernate runs with `ddl-auto: validate`, so a mismatch between code and database fails at startup instead of silently changing tables.
- **Tests use real PostgreSQL and Redis** through Testcontainers, because the behaviour being tested (sequences, unique constraints, Lua scripts) does not exist in in-memory substitutes.
- **Own login with BCrypt and JWT.** Tokens are signed with HS256 because the same service issues and checks them, so a public/private key pair would add nothing. The decoder pins the algorithm.
- **Login does not reveal which emails exist.** Unknown email and wrong password return the same body, and both do one BCrypt comparison so they take the same time. (Signup does reveal it with a 409; hiding that needs email verification, which is out of scope.)
- **Short codes are a database sequence in base62.** A sequence never repeats, so generated codes never collide and there is no "generate, check, retry" loop as with random codes. The price is that codes are guessable in order, so a short link must not be treated as a secret. The one possible clash is with a custom alias someone already picked; then the next number is used.
- **Alias conflicts are decided by the unique constraint,** not by a query beforehand, so two simultaneous requests cannot both win.
- **Destination URLs** must be http or https and resolve to public addresses. The check runs at creation only. This server never fetches the URL, so a later DNS change cannot be used to attack it.
- **Redis in front of the redirect lookup.** Redirects are by far the most frequent request and the data almost never changes, which is the ideal case for a cache. Entries live 10 minutes, or until the link expires if that is sooner. Deactivating a link writes the database first and then evicts. A redirect that read the old row just before can still re-cache it for up to one TTL; that small window is accepted instead of adding locks.
- **Redis can fail.** Cache errors are logged and the database answers instead.
- **302 with `no-store`, not 301.** Browsers cache a 301 permanently, which would hide clicks and keep deactivated links alive.
- **404 or 410.** 404 means the code never existed; 410 means it expired or was deactivated.
- **Rate limiting is split in two.** This repository decides *what* to limit (logins and redirects per IP, link creation per user) and answers 429 with `Retry-After`. The algorithm is a separate library, [rate-limiter](https://github.com/Pratham-cpp/rate-limiter). **It is not connected yet**, so nothing is limited until it is; the application logs a warning at startup.
- **If Redis is down, requests are let through.** For a URL shortener, a short time without limits is better than an outage.
- **No raw IP addresses are stored.** Limit keys contain an HMAC of the address. `TRUSTED_PROXIES` says how many entries of `X-Forwarded-For` to believe, counted from the right, because callers can fake the ones on the left.
- **Clicks are written in the background.** The redirect only puts a click into a bounded in-memory queue; one worker thread inserts batches of up to 500. Clicks still in the queue are saved on a normal shutdown but lost if the process crashes. That is acceptable for statistics and avoids running a message broker.
- **The queue is bounded and drops when full** (counted in the `clicks.dropped` metric). An unbounded queue would turn a slow database into an out-of-memory crash.
- **The daily rollup recounts recent days and overwrites** instead of adding increments. It can therefore run twice, run on several servers, or catch up after a pause, always with the same result.
- **Privacy.** Only the referrer's host is stored, never the full URL, and no IP address in any form.
- **Stats combine two sources.** Finished days come from the small `daily_link_stats` table; today is counted live, so it is never minutes behind. All days are UTC. Every hot query was checked with `EXPLAIN ANALYZE` against 1 million clicks: see [docs/query-plans.md](docs/query-plans.md).
- **Text to SQL calls the Google Gemini API over plain HTTP,** using a model with a free plan. One request with a system prompt (schema, rules, examples) and a JSON schema for the answer, so there is no text to pick apart. The model never learns the user's id; it writes the bind parameter `:user_id`, and the server fills it in from the login token.
- **The free Gemini plan has conditions.** Google may use the questions to improve its products and have people read them, so only the question and the table descriptions are sent, never links or clicks, and the UI warns about it. Google also does not allow the free plan for apps offered to users in the European Economic Area, Switzerland or the United Kingdom ([terms](https://ai.google.dev/gemini-api/terms)).
- **Generated SQL is untrusted.** The prompt asks for safe SQL, but a prompt is not a security control. Nothing runs without passing the SQL guard.
- **The SQL guard is an allow list, not a block list.** It parses the query, rebuilds every clause from the parts it recognises and refuses the query if the result differs from the original. SQL features nobody thought of are therefore refused by default. Every SELECT inside the query must filter `links` by `:user_id` and tie clicks to those links. Some harmless queries are refused too; that is the accepted price. See [docs/part-9-sql-guard.md](docs/part-9-sql-guard.md).
- **The database is a second, independent wall.** Generated SQL runs as a user that can only read two tables, in a read-only transaction, for at most 3 seconds and 100 rows. Row level security hides other users' rows even from a query without any filter, so a mistake in the guard alone does not leak data.
- **Every question is logged** with the generated SQL and the outcome in `query_audit_log`, including refused ones.
- **Short access tokens, rotating refresh tokens.** An access token lasts 15 minutes and lives in the page's memory. The refresh token lasts 14 days in an HttpOnly cookie, is stored only as a hash, and works once. If an already used one appears again, that login is ended, because it was probably copied.
- **The refresh cookie is `SameSite=None` in production,** because the UI (Vercel) and API (Render) are different sites. Browsers that block third-party cookies, such as Safari, will ask users to log in again after a page reload. Putting both under one domain fixes that.
- **One error format everywhere:** RFC 9457 problem details plus `code` for programs and `requestId` for finding the log lines.
- **Logs** are JSON in production (`SPRING_PROFILES_ACTIVE=prod`), with the request ID in every line and no IP addresses or query strings.
- **Shutdown** finishes running requests first and then saves queued clicks.

The API is described at `/v3/api-docs`, with a page to try it at `/swagger-ui.html`.

## AI evaluation

26 questions with known answers check how often text to SQL gets it right: see [docs/ai-evaluation.md](docs/ai-evaluation.md).

**Score: not measured yet.** It needs a Gemini API key.

## Load test

One API container with 2 CPUs and 512 MB, everything on one laptop. Details, conditions and the
connection leak this test uncovered: [docs/load-test.md](docs/load-test.md).

| | Requests per second | Median | p95 |
|---|---|---|---|
| Redirects, steady load | 500 | 1.5 ms | 2.1 ms |
| Redirects, peak | about 1,770 | 7.7 ms | 88 ms |

No request failed and no click was lost.

## At 100 times the traffic

Taking the steady 500 redirects per second as today's traffic, that means 50,000 per second and over
4 billion clicks a day. In the order in which things would break:

1. **API servers.** The API's CPU is the limit in the load test. Requests need no server-side session, so more
   servers behind a load balancer work without code changes: about 30 of the tested size, plus reserve.
2. **Redirects closer to the visitor.** Keep the busiest links in each server's memory for a few seconds in
   front of Redis, or answer them at a CDN edge. The price: a deactivated link lives on that much longer.
3. **Clicks.** The in-memory queue loses clicks in a crash, and one PostgreSQL server cannot sensibly store billions of
   rows a day. Clicks would go to a durable log such as Kafka, and from there into a column store such as ClickHouse.
   At an intermediate size, partitioning `click_events` by day is enough, since old days can then be dropped cheaply.
4. **Database reads.** Read replicas for cache misses, statistics and generated SQL, so that a heavy question
   cannot slow down link creation. PgBouncer in front, because every API server brings its own connections.
5. **The rollup.** Every server runs the job today. That is harmless because it overwrites, but wasteful; one
   server should take a lock first.

The short code sequence would not need to change: PostgreSQL hands out sequence numbers far faster than people
create links.

## Deployment

Render, Neon and Upstash on free plans, see [docs/deployment.md](docs/deployment.md). GitHub Actions triggers a deploy only after the tests pass. **The free backend sleeps after 15 minutes without traffic**, so the first request after that takes a minute or more.
