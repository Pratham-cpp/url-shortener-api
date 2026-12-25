# Query plans

Measured on PostgreSQL 18 with 100,000 links, 1 million clicks over 90 days, and one very popular
link holding 10% of all clicks. No query scans a whole table.

| Query | Index used | Time |
|---|---|---|
| Redirect lookup | `links_short_code_key` | 0.05 ms |
| Links list, one page | `links_user_id_id_idx`, already in order, so no sort | 0.13 ms |
| Links list, count | `links_user_id_id_idx`, index only | 0.08 ms |
| Clicks per day, finished days | `daily_link_stats_pkey` | 0.08 ms |
| Clicks today, live | `click_events_link_id_clicked_at_idx`, index only | 0.17 ms |
| Top referrers, most popular link | `click_events_link_id_clicked_at_idx` | 13.8 ms |
| Rollup job | `click_events_clicked_at_brin` | 8.9 ms |

Top referrers is the one to watch: it reads every click of the link in the window (33,333 here), so
it grows with popularity. The next step would be a daily rollup per referrer.

Reproduce with a throwaway database:

```bash
docker run -d --rm --name shortener-explain -e POSTGRES_PASSWORD=x postgres:18-alpine
sleep 5
cat src/main/resources/db/migration/V[123]_*.sql scripts/explain.sql | docker exec -i shortener-explain psql -q -U postgres
docker stop shortener-explain
```

## Full output

```
### Redirect: short code lookup
                                                           QUERY PLAN                                                           
--------------------------------------------------------------------------------------------------------------------------------
 Index Scan using links_short_code_key on links  (cost=0.42..8.44 rows=1 width=67) (actual time=0.027..0.028 rows=1.00 loops=1)
   Index Cond: ((short_code)::text = 'code500'::text)
   Index Searches: 1
   Buffers: shared hit=1 read=3
 Planning:
   Buffers: shared hit=49 read=3
 Planning Time: 0.382 ms
 Execution Time: 0.048 ms
(8 rows)

### Links list: a page of 20, newest first
                                                                QUERY PLAN                                                                 
-------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.42..79.16 rows=20 width=67) (actual time=0.070..0.108 rows=20.00 loops=1)
   Buffers: shared hit=23 read=3
   ->  Index Scan using links_user_id_id_idx on links  (cost=0.42..394.12 rows=100 width=67) (actual time=0.069..0.105 rows=20.00 loops=1)
         Index Cond: (user_id = 7)
         Index Searches: 1
         Buffers: shared hit=23 read=3
 Planning:
   Buffers: shared hit=10 read=1
 Planning Time: 0.118 ms
 Execution Time: 0.125 ms
(10 rows)

### Links list: total count
                                                                  QUERY PLAN                                                                  
----------------------------------------------------------------------------------------------------------------------------------------------
 Aggregate  (cost=6.42..6.43 rows=1 width=8) (actual time=0.046..0.046 rows=1.00 loops=1)
   Buffers: shared hit=4
   ->  Index Only Scan using links_user_id_id_idx on links  (cost=0.42..6.17 rows=100 width=8) (actual time=0.027..0.032 rows=100.00 loops=1)
         Index Cond: (user_id = 7)
         Heap Fetches: 0
         Index Searches: 1
         Buffers: shared hit=4
 Planning:
   Buffers: shared hit=5 read=1
 Planning Time: 0.098 ms
 Execution Time: 0.083 ms
(11 rows)

### Stats: clicks per day, finished days
                                                                  QUERY PLAN                                                                  
----------------------------------------------------------------------------------------------------------------------------------------------
 Index Scan using daily_link_stats_pkey on daily_link_stats  (cost=0.43..16.50 rows=3 width=12) (actual time=0.027..0.063 rows=29.00 loops=1)
   Index Cond: ((link_id = 1) AND (day >= (CURRENT_DATE - 29)) AND (day < CURRENT_DATE))
   Index Searches: 1
   Buffers: shared hit=32
 Planning:
   Buffers: shared hit=21
 Planning Time: 0.351 ms
 Execution Time: 0.083 ms
(8 rows)

### Stats: live count for today
                                                                             QUERY PLAN                                                                              
---------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Aggregate  (cost=22.40..22.41 rows=1 width=8) (actual time=0.142..0.143 rows=1.00 loops=1)
   Buffers: shared hit=1 read=5
   ->  Index Only Scan using click_events_link_id_clicked_at_idx on click_events  (cost=0.43..21.29 rows=443 width=0) (actual time=0.047..0.110 rows=446.00 loops=1)
         Index Cond: ((link_id = 1) AND (clicked_at >= date_trunc('day'::text, now())))
         Heap Fetches: 0
         Index Searches: 1
         Buffers: shared hit=1 read=5
 Planning:
   Buffers: shared hit=33 read=2
 Planning Time: 0.564 ms
 Execution Time: 0.168 ms
(11 rows)

### Stats: top referrers of the most popular link, 30 days
                                                                                QUERY PLAN                                                                                 
---------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=9698.77..9698.78 rows=3 width=21) (actual time=13.589..13.592 rows=2.00 loops=1)
   Buffers: shared hit=1229 read=1528
   ->  Sort  (cost=9698.77..9698.78 rows=3 width=21) (actual time=13.587..13.590 rows=2.00 loops=1)
         Sort Key: (count(*)) DESC, referrer
         Sort Method: quicksort  Memory: 25kB
         Buffers: shared hit=1229 read=1528
         ->  HashAggregate  (cost=9698.72..9698.75 rows=3 width=21) (actual time=13.570..13.572 rows=2.00 loops=1)
               Group Key: referrer
               Batches: 1  Memory Usage: 32kB
               Buffers: shared hit=1229 read=1528
               ->  Bitmap Heap Scan on click_events  (cost=981.67..9530.31 rows=33682 width=13) (actual time=2.185..8.800 rows=33333.00 loops=1)
                     Recheck Cond: ((link_id = 1) AND (clicked_at >= (now() - '30 days'::interval)))
                     Heap Blocks: exact=2626
                     Buffers: shared hit=1229 read=1528
                     ->  Bitmap Index Scan on click_events_link_id_clicked_at_idx  (cost=0.00..973.25 rows=33682 width=0) (actual time=1.712..1.713 rows=33333.00 loops=1)
                           Index Cond: ((link_id = 1) AND (clicked_at >= (now() - '30 days'::interval)))
                           Index Searches: 1
                           Buffers: shared hit=5 read=126
 Planning:
   Buffers: shared hit=15
 Planning Time: 0.236 ms
 Execution Time: 13.750 ms
(22 rows)

### Rollup job: everything since yesterday
                                                                      QUERY PLAN                                                                      
------------------------------------------------------------------------------------------------------------------------------------------------------
 HashAggregate  (cost=8361.18..8586.93 rows=15050 width=20) (actual time=6.515..8.144 rows=14013.00 loops=1)
   Group Key: link_id, ((clicked_at AT TIME ZONE 'UTC'::text))::date
   Batches: 1  Memory Usage: 1305kB
   Buffers: shared hit=199 read=1
   ->  Bitmap Heap Scan on click_events  (cost=15.80..8248.31 rows=15050 width=12) (actual time=0.940..3.693 rows=15568.00 loops=1)
         Recheck Cond: (clicked_at >= (CURRENT_DATE - 1))
         Rows Removed by Index Recheck: 9072
         Heap Blocks: lossy=195
         Buffers: shared hit=199 read=1
         ->  Bitmap Index Scan on click_events_clicked_at_brin  (cost=0.00..12.04 rows=16129 width=0) (actual time=0.087..0.088 rows=1950.00 loops=1)
               Index Cond: (clicked_at >= (CURRENT_DATE - 1))
               Index Searches: 1
               Buffers: shared hit=4 read=1
 Planning:
   Buffers: shared hit=7
 Planning Time: 0.214 ms
 Execution Time: 8.924 ms
(17 rows)

```
