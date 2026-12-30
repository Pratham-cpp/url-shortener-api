-- The second wall behind SqlGuard: what generated SQL can do even if the guard has a hole.
-- See docs/part-9-sql-guard.md.

-- A role that nobody can log in with. It only carries permissions. The login role, which has a
-- password, is created by hand as a member of it, because a password does not belong in a migration.
-- Roles belong to the whole server and not to one database, so it may already exist.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'analytics_reader') THEN
        CREATE ROLE analytics_reader NOLOGIN;
    END IF;
END
$$;

-- Columns are listed, so a column added later stays private until someone decides otherwise.
GRANT SELECT (id, user_id, short_code, original_url, created_at, expires_at, is_active) ON links TO analytics_reader;
GRANT SELECT (id, link_id, clicked_at, country, referrer, user_agent) ON click_events TO analytics_reader;

-- Row level security: PostgreSQL adds these conditions to every query on the two tables. The
-- application itself is not affected, because it owns the tables and owners are exempt.
-- ReadOnlyQueryRunner sets app.user_id. If it is missing, the condition is null and no row is visible.
ALTER TABLE links ENABLE ROW LEVEL SECURITY;
ALTER TABLE click_events ENABLE ROW LEVEL SECURITY;

CREATE POLICY own_links ON links FOR SELECT TO analytics_reader
    USING (user_id = nullif(current_setting('app.user_id', true), '')::bigint);

-- The inner query is filtered by the policy above, so it only finds the user's own links.
CREATE POLICY own_clicks ON click_events FOR SELECT TO analytics_reader
    USING (link_id IN (SELECT id FROM links));
