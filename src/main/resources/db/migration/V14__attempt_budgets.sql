ALTER TABLE establishment_settings
    ADD COLUMN attempt_budget_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN session_limit integer CHECK (session_limit BETWEEN 1 AND 200),
    ADD COLUMN tenant_limit integer CHECK (tenant_limit BETWEEN 1 AND 200),
    ADD COLUMN budget_minutes integer CHECK (budget_minutes BETWEEN 1 AND 60),
    ADD CONSTRAINT ck_attempt_budget CHECK (NOT attempt_budget_enabled OR
        (session_limit IS NOT NULL AND tenant_limit IS NOT NULL AND budget_minutes IS NOT NULL
         AND session_limit <= tenant_limit));

CREATE TABLE booking_budgets (
    establishment_id bigint NOT NULL REFERENCES establishments(id) ON DELETE CASCADE,
    scope_key varchar(64) NOT NULL CHECK (scope_key = 'tenant' OR scope_key ~ '^[0-9a-f]{64}$'),
    expires_at timestamptz NOT NULL,
    used integer NOT NULL CHECK (used BETWEEN 1 AND 200),
    PRIMARY KEY (establishment_id, scope_key)
);
CREATE INDEX booking_budget_expiry ON booking_budgets(expires_at);

-- Called after locking the establishment and checking the submission digest.
CREATE FUNCTION reserve_booking_budget(shop bigint, browser_key text, shop_cap integer,
                                       browser_cap integer, minutes integer)
RETURNS boolean LANGUAGE plpgsql AS $$
DECLARE
    instant_now timestamptz := clock_timestamp();
    deadline timestamptz;
    consumed integer;
BEGIN
    SELECT used, expires_at INTO consumed, deadline FROM booking_budgets
        WHERE establishment_id = shop AND scope_key = 'tenant' AND expires_at > instant_now;
    IF consumed >= shop_cap THEN RETURN false; END IF;
    IF deadline IS NULL THEN deadline := instant_now + make_interval(mins => minutes); END IF;

    IF EXISTS (SELECT 1 FROM booking_budgets WHERE establishment_id = shop
               AND scope_key = browser_key AND expires_at > instant_now AND used >= browser_cap)
    THEN RETURN false; END IF;

    INSERT INTO booking_budgets AS b (establishment_id, scope_key, expires_at, used)
        VALUES (shop, 'tenant', deadline, 1), (shop, browser_key, deadline, 1)
    ON CONFLICT (establishment_id, scope_key) DO UPDATE SET
        used = CASE WHEN b.expires_at <= instant_now THEN 1 ELSE b.used + 1 END,
        expires_at = excluded.expires_at;
    RETURN true;
END;
$$;
