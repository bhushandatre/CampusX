-- Reports and moderation. A listing with 3 open reports is hidden automatically until a moderator decides.
ALTER TABLE listings ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE reports (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    listing_id  BIGINT       NOT NULL,
    reporter_id BIGINT       NOT NULL,
    reason      VARCHAR(20)  NOT NULL,          -- SCAM | FAKE | OFFENSIVE | PROHIBITED | OTHER
    details     VARCHAR(500) NULL,
    status      VARCHAR(20)  NOT NULL,          -- OPEN | DISMISSED | ACTIONED
    created_at  TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    resolved_at TIMESTAMP(6) NULL,
    resolved_by BIGINT       NULL,
    CONSTRAINT uk_reports_listing_reporter UNIQUE (listing_id, reporter_id),   -- one report per person
    CONSTRAINT fk_reports_listing FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    CONSTRAINT fk_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id),
    INDEX idx_reports_status_created (status, created_at)
) ENGINE = InnoDB;
