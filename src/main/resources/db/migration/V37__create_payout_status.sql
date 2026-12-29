CREATE TABLE payout_status (
    flight_record_id BIGINT PRIMARY KEY,
    paid_main        BOOLEAN NOT NULL DEFAULT FALSE,
    paid_group       BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by       VARCHAR(255),
    updated_at       TIMESTAMP
);
