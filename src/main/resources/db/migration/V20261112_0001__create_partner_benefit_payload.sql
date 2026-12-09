CREATE TABLE partner_benefit_payload (
    partner_id BIGINT PRIMARY KEY,
    payload TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
