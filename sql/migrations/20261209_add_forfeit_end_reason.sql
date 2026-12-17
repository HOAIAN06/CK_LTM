ALTER TABLE matches
    DROP CONSTRAINT IF EXISTS matches_end_reason_check;

ALTER TABLE matches
    ADD CONSTRAINT matches_end_reason_check
    CHECK (end_reason IN ('NORMAL', 'DISCONNECT', 'FORFEIT'));
