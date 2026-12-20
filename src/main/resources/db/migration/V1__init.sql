-- V1: the whole relational schema. Flyway runs this once and records it in flyway_schema_history.
-- Never edit a migration that has run; add V2__... instead.

CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    name          VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE = InnoDB;

CREATE TABLE refresh_tokens (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    token_hash CHAR(64)     NOT NULL,           -- SHA-256 hex of the raw token; raw token never stored
    expires_at TIMESTAMP(6) NOT NULL,
    revoked    BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB;

CREATE TABLE categories (
    id   BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    CONSTRAINT uk_categories_name UNIQUE (name)
) ENGINE = InnoDB;

INSERT INTO categories (name) VALUES ('Electronics'), ('Books'), ('Cycles'), ('ID cards'), ('Clothing'), ('Other');

CREATE TABLE listings (
    id            BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id      BIGINT        NOT NULL,
    type          VARCHAR(20)   NOT NULL,       -- LOST_FOUND | SALE
    title         VARCHAR(120)  NOT NULL,
    description   TEXT          NOT NULL,
    category_id   BIGINT        NOT NULL,
    price         DECIMAL(10,2) NULL,           -- only for SALE
    status        VARCHAR(20)   NOT NULL,       -- OPEN | RESERVED | CLAIMED | CLOSED
    location_text VARCHAR(200)  NULL,
    version       INT           NOT NULL DEFAULT 0,  -- JPA @Version, optimistic locking
    created_at    TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at    TIMESTAMP(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_listings_owner FOREIGN KEY (owner_id) REFERENCES users (id),
    CONSTRAINT fk_listings_category FOREIGN KEY (category_id) REFERENCES categories (id),
    -- Serves the home feed / filter query: WHERE status = ? AND type = ? ORDER BY created_at DESC
    INDEX idx_listings_status_type_created (status, type, created_at),
    -- Enables MATCH(title, description) AGAINST (...) keyword search
    FULLTEXT INDEX ft_listings_title_description (title, description)
) ENGINE = InnoDB;

CREATE TABLE listing_images (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    listing_id BIGINT       NOT NULL,
    s3_key     VARCHAR(255) NOT NULL,
    position   INT          NOT NULL,
    CONSTRAINT uk_listing_images_position UNIQUE (listing_id, position),
    CONSTRAINT fk_listing_images_listing FOREIGN KEY (listing_id) REFERENCES listings (id) ON DELETE CASCADE
) ENGINE = InnoDB;

CREATE TABLE claims (
    id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    listing_id  BIGINT       NOT NULL,
    claimant_id BIGINT       NOT NULL,
    status      VARCHAR(20)  NOT NULL,
    created_at  TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    -- Second guard against double claims: even if application logic failed, the DB refuses a 2nd row.
    CONSTRAINT uk_claims_listing UNIQUE (listing_id),
    CONSTRAINT fk_claims_listing FOREIGN KEY (listing_id) REFERENCES listings (id),
    CONSTRAINT fk_claims_claimant FOREIGN KEY (claimant_id) REFERENCES users (id)
) ENGINE = InnoDB;
