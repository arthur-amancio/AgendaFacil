ALTER TABLE establishment_settings
    ADD COLUMN protected_booking_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN pending_minutes_per_professional_day INTEGER;

ALTER TABLE establishment_settings
    ADD CONSTRAINT ck_pending_minutes_per_professional_day
    CHECK ((NOT protected_booking_enabled AND pending_minutes_per_professional_day IS NULL)
        OR (pending_minutes_per_professional_day IS NOT NULL AND pending_minutes_per_professional_day BETWEEN 1 AND 1440));
