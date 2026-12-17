CREATE TABLE IF NOT EXISTS quiz_room_reports (
    report_id UUID PRIMARY KEY,
    host_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    pin VARCHAR(6) NOT NULL CHECK (pin ~ '^[0-9]{6}$'),
    title VARCHAR(100) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ NOT NULL,
    configured_duration_seconds INT NOT NULL
        CHECK (configured_duration_seconds BETWEEN 60 AND 900),
    elapsed_seconds INT NOT NULL CHECK (elapsed_seconds BETWEEN 0 AND 900),
    end_reason VARCHAR(20) NOT NULL CHECK (end_reason IN ('TIME_LIMIT', 'FORFEIT')),
    report_data JSONB NOT NULL,
    CHECK (finished_at >= started_at)
);

CREATE INDEX IF NOT EXISTS idx_quiz_room_reports_host_finished
    ON quiz_room_reports (host_id, finished_at DESC);
