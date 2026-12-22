ALTER TABLE verified_order_review
  ADD COLUMN moderation_status VARCHAR(24),
  ADD CONSTRAINT ck_review_moderation_status CHECK (
    moderation_status IN ('AUTO_APPROVED','FLAGGED','CHECK_UNAVAILABLE','STAFF_APPROVED','STAFF_HIDDEN')
  );
