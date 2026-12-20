-- V8: search vocabulary, admin audit log, image processing, ratings, saved searches, offers, watchlist,
-- web push subscriptions.

-- Words seen in listing titles/descriptions with how often. Used to correct typos in search ("calculater").
CREATE TABLE search_terms (
    term VARCHAR(40) NOT NULL PRIMARY KEY,
    freq INT         NOT NULL DEFAULT 1
) ENGINE = InnoDB;

-- Append-only record of every admin decision: who did what to which target, and when.
CREATE TABLE admin_audit_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    admin_id    BIGINT       NOT NULL,
    action      VARCHAR(40)  NOT NULL,
    target_type VARCHAR(20)  NOT NULL,          -- LISTING | USER
    target_id   BIGINT       NOT NULL,
    details     VARCHAR(500) NULL,
    created_at  TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_audit_admin FOREIGN KEY (admin_id) REFERENCES users (id),
    INDEX idx_audit_created (created_at),
    INDEX idx_audit_target (target_type, target_id)
) ENGINE = InnoDB;

-- Image pipeline: PENDING until the worker has checked it, made a thumbnail and a perceptual hash.
ALTER TABLE listing_images
    ADD COLUMN status       VARCHAR(20)  NOT NULL DEFAULT 'PENDING',   -- PENDING | READY | REJECTED
    ADD COLUMN thumb_key    VARCHAR(255) NULL,
    ADD COLUMN dhash        BIGINT       NULL,                        -- 64-bit difference hash of the photo
    ADD COLUMN processed_at TIMESTAMP(6) NULL;

-- Ratings: the person who got the item rates the owner of the post, once per listing.
CREATE TABLE ratings (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    listing_id BIGINT       NOT NULL,
    rater_id   BIGINT       NOT NULL,
    ratee_id   BIGINT       NOT NULL,
    stars      INT          NOT NULL,
    comment    VARCHAR(300) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_ratings_listing_rater UNIQUE (listing_id, rater_id),
    CONSTRAINT ck_ratings_stars CHECK (stars BETWEEN 1 AND 5),
    CONSTRAINT fk_ratings_listing FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    CONSTRAINT fk_ratings_rater FOREIGN KEY (rater_id) REFERENCES users (id),
    CONSTRAINT fk_ratings_ratee FOREIGN KEY (ratee_id) REFERENCES users (id),
    INDEX idx_ratings_ratee_created (ratee_id, created_at)
) ENGINE = InnoDB;

-- Running totals so a post card shows the owner's trust score without an aggregate query.
ALTER TABLE users
    ADD COLUMN rating_sum   INT NOT NULL DEFAULT 0,
    ADD COLUMN rating_count INT NOT NULL DEFAULT 0;

CREATE TABLE saved_searches (
    id          BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT        NOT NULL,
    q           VARCHAR(100)  NULL,
    type        VARCHAR(20)   NULL,
    category_id BIGINT        NULL,
    max_price   DECIMAL(10,2) NULL,
    created_at  TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_saved_searches_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    INDEX idx_saved_searches_user (user_id),
    INDEX idx_saved_searches_type_category (type, category_id)
) ENGINE = InnoDB;

CREATE TABLE offers (
    id             BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    listing_id     BIGINT        NOT NULL,
    buyer_id       BIGINT        NOT NULL,
    amount         DECIMAL(10,2) NOT NULL,
    counter_amount DECIMAL(10,2) NULL,
    message        VARCHAR(200)  NULL,
    status         VARCHAR(20)   NOT NULL,       -- PENDING | COUNTERED | ACCEPTED | REJECTED | WITHDRAWN
    version        INT           NOT NULL DEFAULT 0,
    created_at     TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- One live offer per buyer per listing; NULL for finished offers, and NULLs never clash in a UNIQUE key.
    active_listing_id BIGINT AS (CASE WHEN status IN ('PENDING', 'COUNTERED') THEN listing_id END) STORED,
    CONSTRAINT uk_offers_active UNIQUE (active_listing_id, buyer_id),
    -- No ON DELETE CASCADE: MySQL forbids it on a base column of a stored generated column (listings are
    -- never deleted anyway, only closed).
    CONSTRAINT fk_offers_listing FOREIGN KEY (listing_id) REFERENCES listings (id),
    CONSTRAINT fk_offers_buyer FOREIGN KEY (buyer_id) REFERENCES users (id),
    INDEX idx_offers_listing_status (listing_id, status),
    INDEX idx_offers_buyer_created (buyer_id, created_at)
) ENGINE = InnoDB;

CREATE TABLE watchlist (
    user_id    BIGINT        NOT NULL,
    listing_id BIGINT        NOT NULL,
    price_seen DECIMAL(10,2) NULL,             -- price when saved; a lower price later is a "price drop"
    created_at TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (user_id, listing_id),
    CONSTRAINT fk_watchlist_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_watchlist_listing FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE CASCADE,
    INDEX idx_watchlist_listing (listing_id)
) ENGINE = InnoDB;

CREATE TABLE push_subscriptions (
    id            BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT        NOT NULL,
    endpoint      VARCHAR(1000) NOT NULL,
    endpoint_hash CHAR(64)      NOT NULL,      -- SHA-256 of endpoint; a 1000-char column is too long to index
    p256dh        VARCHAR(120)  NOT NULL,      -- browser's public key (base64url)
    auth          VARCHAR(40)   NOT NULL,      -- browser's auth secret (base64url)
    created_at    TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_push_endpoint UNIQUE (endpoint_hash),
    CONSTRAINT fk_push_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    INDEX idx_push_user (user_id)
) ENGINE = InnoDB;

-- Server-generated keys that must survive restarts and be shared by all instances (VAPID key pair).
CREATE TABLE app_keys (
    name  VARCHAR(50)  NOT NULL PRIMARY KEY,
    value VARCHAR(500) NOT NULL
) ENGINE = InnoDB;

-- W3C traceparent of the request that wrote the event, so the trace continues through the relay into Kafka.
ALTER TABLE outbox_events ADD COLUMN trace_parent VARCHAR(100) NULL;
