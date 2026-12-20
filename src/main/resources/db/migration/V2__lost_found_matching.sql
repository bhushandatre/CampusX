-- V2: say whether a LOST_FOUND listing is a LOST item or a FOUND item, and store matches between them.

ALTER TABLE listings ADD COLUMN kind VARCHAR(10) NULL AFTER type;   -- LOST | FOUND, only for LOST_FOUND

-- Existing rows: people wrote "Lost: ..." in the title; everything else was a found item.
UPDATE listings SET kind = CASE WHEN LOWER(title) LIKE 'lost%' THEN 'LOST' ELSE 'FOUND' END
WHERE type = 'LOST_FOUND';

-- Candidate lookup for the matcher: open LOST_FOUND listings of one kind, newest first.
CREATE INDEX idx_listings_type_kind_status_created ON listings (type, kind, status, created_at);

CREATE TABLE listing_matches (
    id               BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    lost_listing_id  BIGINT       NOT NULL,
    found_listing_id BIGINT       NOT NULL,
    score            INT          NOT NULL,   -- 0..100
    reasons          VARCHAR(255) NOT NULL,   -- e.g. "Same category,3 shared words,Same place"
    created_at       TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- A pair is stored once, so a replayed Kafka event cannot create a duplicate match or alert.
    CONSTRAINT uk_listing_matches_pair UNIQUE (lost_listing_id, found_listing_id),
    CONSTRAINT fk_listing_matches_lost FOREIGN KEY (lost_listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    CONSTRAINT fk_listing_matches_found FOREIGN KEY (found_listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    INDEX idx_listing_matches_found (found_listing_id)
) ENGINE = InnoDB;
