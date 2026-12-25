-- Seeds a throwaway database and shows the plan of every hot query. See docs/query-plans.md.
\set ON_ERROR_STOP on
\timing off
INSERT INTO users (email, password_hash) SELECT 'u' || i || '@example.com', 'x' FROM generate_series(1, 1000) i;
INSERT INTO links (user_id, short_code, original_url)
  SELECT 1 + i % 1000, 'code' || i, 'https://example.com/' || i FROM generate_series(1, 100000) i;
-- 1 million clicks over 90 days, inserted in time order as in real life. Link 1 is very popular (10%).
INSERT INTO click_events (link_id, clicked_at, referrer)
  SELECT CASE WHEN i % 10 = 0 THEN 1 ELSE 1 + (i::bigint * 7919) % 100000 END,
         now() - interval '90 days' + i * interval '7.776 seconds',
         (ARRAY['news.example', 'mail.example', 'social.example', NULL])[1 + i % 4]
  FROM generate_series(1, 1000000) i;
INSERT INTO daily_link_stats SELECT link_id, (clicked_at AT TIME ZONE 'UTC')::date, count(*) FROM click_events GROUP BY 1, 2;
VACUUM ANALYZE;

\echo '### Redirect: short code lookup'
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM links WHERE short_code = 'code500';
\echo '### Links list: a page of 20, newest first'
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM links WHERE user_id = 7 ORDER BY id DESC LIMIT 20;
\echo '### Links list: total count'
EXPLAIN (ANALYZE, BUFFERS) SELECT count(id) FROM links WHERE user_id = 7;
\echo '### Stats: clicks per day, finished days'
EXPLAIN (ANALYZE, BUFFERS) SELECT day, click_count FROM daily_link_stats
  WHERE link_id = 1 AND day >= current_date - 29 AND day < current_date;
\echo '### Stats: live count for today'
EXPLAIN (ANALYZE, BUFFERS) SELECT count(*) FROM click_events
  WHERE link_id = 1 AND clicked_at >= date_trunc('day', now());
\echo '### Stats: top referrers of the most popular link, 30 days'
EXPLAIN (ANALYZE, BUFFERS) SELECT referrer, count(*) AS clicks FROM click_events
  WHERE link_id = 1 AND clicked_at >= now() - interval '30 days'
  GROUP BY referrer ORDER BY clicks DESC, referrer LIMIT 10;
\echo '### Rollup job: everything since yesterday'
EXPLAIN (ANALYZE, BUFFERS) SELECT link_id, (clicked_at AT TIME ZONE 'UTC')::date, count(*) FROM click_events
  WHERE clicked_at >= current_date - 1 GROUP BY 1, 2;
