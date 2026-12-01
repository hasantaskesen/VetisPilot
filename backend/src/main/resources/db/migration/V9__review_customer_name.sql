-- V9 – the name the channel shows for a review (US-51), e.g. "Anna K."
-- Only the first name and the initial of the last name come from the channel (data minimisation, GDPR);
-- the review text stays in the language the customer wrote it in.
ALTER TABLE reviews ADD COLUMN customer_name VARCHAR(60);
CREATE INDEX idx_reviews_created ON reviews (created_at DESC);
