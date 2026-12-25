CREATE TABLE click_events (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    link_id    BIGINT      NOT NULL REFERENCES links (id),
    clicked_at TIMESTAMPTZ NOT NULL,
    country    CHAR(2),        -- ISO 3166 code
    referrer   VARCHAR(255),   -- host name only
    user_agent VARCHAR(512)
);

CREATE INDEX click_events_link_id_clicked_at_idx ON click_events (link_id, clicked_at);

-- The rollup job reads "all clicks since day X" for every link, which the index above cannot
-- serve. Rows arrive in time order, so a BRIN index does the job at a tiny fraction of the size.
CREATE INDEX click_events_clicked_at_brin ON click_events USING brin (clicked_at);

CREATE TABLE daily_link_stats (
    link_id     BIGINT NOT NULL REFERENCES links (id),
    day         DATE   NOT NULL,   -- UTC
    click_count BIGINT NOT NULL,
    PRIMARY KEY (link_id, day)
);
