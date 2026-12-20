-- "Email me a match update in N days": the owner of a lost/found post picks the time, a scheduled job sends it.
ALTER TABLE listings ADD COLUMN match_email_at TIMESTAMP(6) NULL;
CREATE INDEX idx_listings_match_email_at ON listings (match_email_at);
