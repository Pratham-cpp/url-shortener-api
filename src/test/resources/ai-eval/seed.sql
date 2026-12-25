-- Fixed data for the AI evaluation. ? is the id of the evaluated user (used 5 times).
-- Every expected answer in questions.json can be worked out by hand from this file.
INSERT INTO links (user_id, short_code, original_url, created_at, expires_at, is_active) VALUES
  (?, 'ev-docs',  'https://docs.example.com/start', '2026-11-01T00:00Z', NULL, TRUE),
  (?, 'ev-blog',  'https://blog.example.com/post',  '2026-11-05T00:00Z', NULL, TRUE),
  (?, 'ev-sale',  'https://shop.example.com/sale',  '2026-11-10T00:00Z', '2026-11-30T00:00Z', TRUE),
  (?, 'ev-old',   'https://old.example.com',        '2026-10-01T00:00Z', NULL, FALSE),
  (?, 'ev-quiet', 'https://quiet.example.com',      '2026-11-20T00:00Z', NULL, TRUE);
