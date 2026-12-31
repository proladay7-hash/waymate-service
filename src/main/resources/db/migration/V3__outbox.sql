-- Messages for other services. They are written in the transaction of the change they report and sent to Kafka
-- afterwards (OutboxRelay), so a message is never lost and never sent for a change that was rolled back.
CREATE TABLE outbox (
    id         uuid PRIMARY KEY,
    seq        bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    topic      text        NOT NULL,
    event_key  text        NOT NULL,
    payload    text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- When riders nearby were alerted. Requests from before this version count as done, nobody is alerted again.
ALTER TABLE sos_requests ADD COLUMN alerted_at timestamptz;
UPDATE sos_requests SET alerted_at = created_at;
CREATE INDEX sos_requests_not_alerted ON sos_requests (created_at) WHERE alerted_at IS NULL;

-- notifications and device_tokens now belong to notification-service, which copies them into its own schema at
-- its first start. The old tables stay until a later version, because dropping them could race with that copy.
