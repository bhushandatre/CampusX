-- Transactional outbox: events are written in the SAME transaction as the data change, then a relay
-- publishes them to Kafka. A crash after commit no longer loses the event; it is sent when the app restarts.
CREATE TABLE outbox_events (
    id         BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    topic      VARCHAR(100)  NOT NULL,
    msg_key    VARCHAR(200)  NOT NULL,
    payload    TEXT          NOT NULL,
    created_at TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    sent_at    TIMESTAMP(6)  NULL,
    attempts   INT           NOT NULL DEFAULT 0,
    -- The relay scans "WHERE sent_at IS NULL ORDER BY id"
    INDEX idx_outbox_unsent (sent_at, id)
) ENGINE = InnoDB;

-- ShedLock: one row per scheduled job; an instance runs a job only while it holds the row's lock.
CREATE TABLE shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    locked_by  VARCHAR(255) NOT NULL
) ENGINE = InnoDB;
