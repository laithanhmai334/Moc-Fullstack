ALTER TABLE verified_order_review
  ADD COLUMN moderation_attempts SMALLINT NOT NULL DEFAULT 0,
  ADD COLUMN moderation_next_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  DROP CONSTRAINT ck_review_moderation_status,
  ADD CONSTRAINT ck_review_moderation_status CHECK (
    moderation_status IN ('PENDING','AUTO_APPROVED','FLAGGED','CHECK_UNAVAILABLE','STAFF_APPROVED','STAFF_HIDDEN')
  );

CREATE INDEX ix_review_moderation_due ON verified_order_review(moderation_next_at)
  WHERE moderation_status='PENDING';

-- A review awaiting its automatic check is announced once the check has an outcome.
CREATE OR REPLACE FUNCTION notify_review_change() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  event_kind TEXT;
BEGIN
  IF NEW.moderation_status = 'PENDING' THEN
    RETURN NEW;
  ELSIF TG_OP = 'INSERT' OR (OLD.moderation_status = 'PENDING'
      AND NEW.moderation_status IN ('AUTO_APPROVED','FLAGGED','CHECK_UNAVAILABLE')) THEN
    event_kind := CASE WHEN NEW.visible THEN 'REVIEW_SUBMITTED' ELSE 'REVIEW_PENDING' END;
  ELSIF NEW.visible IS DISTINCT FROM OLD.visible THEN
    event_kind := CASE WHEN NEW.visible THEN 'REVIEW_VISIBLE' ELSE 'REVIEW_HIDDEN' END;
  ELSE
    RETURN NEW;
  END IF;
  INSERT INTO order_notification(order_id, audience, category, kind)
    VALUES (NEW.order_id, 'ADMIN', 'REVIEW', event_kind), (NEW.order_id, 'OWNER', 'REVIEW', event_kind);
  RETURN NEW;
END;
$$;

DROP TRIGGER review_change_notification ON verified_order_review;
CREATE TRIGGER review_change_notification AFTER INSERT OR UPDATE OF visible, moderation_status ON verified_order_review
  FOR EACH ROW EXECUTE FUNCTION notify_review_change();
