CREATE TABLE booking_submissions (
    establishment_id bigint NOT NULL REFERENCES establishments(id) ON DELETE CASCADE,
    digest varchar(64) NOT NULL,
    admitted boolean NOT NULL,
    appointment_id bigint REFERENCES appointments(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (establishment_id, digest),
    CHECK (admitted OR appointment_id IS NULL)
);
CREATE INDEX booking_submissions_age ON booking_submissions(created_at);
