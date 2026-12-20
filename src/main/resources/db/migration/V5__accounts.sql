-- Email verification, password reset, bans and email alert preferences.
ALTER TABLE users
    ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN banned         BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN email_alerts   BOOLEAN NOT NULL DEFAULT TRUE;

-- Accounts created before verification existed are trusted.
UPDATE users SET email_verified = TRUE;

-- One-time links sent by email. Like refresh tokens, only the SHA-256 of the raw token is stored,
-- so a database leak does not leak working links.
CREATE TABLE account_tokens (
    id         BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    purpose    VARCHAR(20)  NOT NULL,          -- VERIFY_EMAIL | RESET_PASSWORD
    token_hash CHAR(64)     NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    used_at    TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_account_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_account_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB;
