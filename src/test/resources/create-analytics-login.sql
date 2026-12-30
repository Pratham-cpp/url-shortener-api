-- The same login as in docs/part-9-sql-guard.md. The permissions come from migration V6.
CREATE ROLE analytics_reader NOLOGIN;
CREATE ROLE analytics_app LOGIN PASSWORD 'test-only' IN ROLE analytics_reader;
