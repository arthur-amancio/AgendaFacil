-- Existing appointments have no verified attendee snapshot; keep those values null.
ALTER TABLE appointments ADD COLUMN attendee_name VARCHAR(120);
