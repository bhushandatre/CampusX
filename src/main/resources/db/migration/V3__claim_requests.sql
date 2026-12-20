-- Claims on found items become requests the finder approves or rejects.
-- A finder can set a question only the real owner can answer ("What name is written on the back?").

ALTER TABLE listings ADD COLUMN verification_question VARCHAR(200) NULL;

ALTER TABLE claims
    ADD COLUMN answer     VARCHAR(500) NULL,
    ADD COLUMN decided_at TIMESTAMP(6) NULL;

UPDATE claims SET status = 'APPROVED', decided_at = created_at WHERE status = 'ACTIVE';

-- Many people may ask to claim one listing, but each person only once.
-- Added before dropping the old unique key so the listing_id foreign key always has an index.
ALTER TABLE claims ADD CONSTRAINT uk_claims_listing_claimant UNIQUE (listing_id, claimant_id);
ALTER TABLE claims DROP INDEX uk_claims_listing;

-- Still at most ONE approved claim per listing, enforced by the database. MySQL has no partial indexes
-- (PostgreSQL: CREATE UNIQUE INDEX ... WHERE status = 'APPROVED'), so a generated column holds listing_id
-- only for APPROVED rows and NULL otherwise; UNIQUE ignores NULLs.
ALTER TABLE claims
    ADD COLUMN approved_listing_id BIGINT AS (CASE WHEN status = 'APPROVED' THEN listing_id END) STORED,
    ADD CONSTRAINT uk_claims_one_approved UNIQUE (approved_listing_id);
