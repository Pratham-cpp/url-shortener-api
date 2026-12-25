# Load test

[`scripts/load-test.js`](../scripts/load-test.js) runs for about a minute with [k6](https://k6.io).

## Result, 25 December 2026

Everything ran on one laptop (Ryzen 7 6800H): k6, PostgreSQL, Redis and one API container limited to
**2 CPUs and 512 MB**. There was no real network in between, so expect higher latency in production. The
free Render instance has 0.1 CPU, a twentieth of this, and was not measured. Rate limiting was not
connected.

| Steady load, 25 s | Requests per second | Median | p95 | p99 |
|---|---|---|---|---|
| Redirect | 500 | 1.5 ms | 2.1 ms | 3.4 ms |
| Create a link | 10 | 5.2 ms | 8.3 ms | 16.4 ms |
| Statistics | 10 | 4.1 ms | 7.9 ms | 20.2 ms |

| Peak, 50 users without pauses, 20 s | Requests per second | Median | p95 | p99 |
|---|---|---|---|---|
| Redirect | **about 1,770** | 7.7 ms | 88 ms | 93 ms |

- No request failed. All 62,554 redirects of the run were stored as clicks, none were dropped.
- At the peak the API used both of its CPUs fully, while PostgreSQL was at 14% of one CPU and Redis at
  6%. The API's CPU is the limit, so more API servers would raise the throughput.
- The redirects go to 100 links, so nearly all of them are answered from Redis. Traffic spread over
  millions of links would reach the database more often.

## The bug it found

In the first run 97% of the link creations and statistics requests failed after 5 seconds, while
PostgreSQL was idle. The statistics query used `JdbcClient...stream()`, which keeps its database
connection until the stream is closed, and nothing closed it. Ten statistics requests emptied the pool of
ten connections. The unit and API tests had all passed, because none of them made that many requests.
The query now uses `list()`, and `StatsApiTest.connectionsAreReturnedToThePool` keeps it that way.

## Run it

Start the API, then:

```bash
k6 run -e API=http://localhost:8080 scripts/load-test.js
```

It creates a user, links and clicks, so use a throwaway database. Once the rate limiter is connected,
the test will mostly measure 429 answers, because all requests come from one address. Raise the limits
for the test run.
