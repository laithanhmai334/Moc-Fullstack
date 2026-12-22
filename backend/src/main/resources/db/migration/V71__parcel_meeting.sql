ALTER TABLE order_delivery
 ADD COLUMN meeting_location varchar(300),
 ADD COLUMN meeting_at timestamptz,
 ADD COLUMN meeting_confirmed boolean NOT NULL DEFAULT false,
 ADD COLUMN meeting_change_note varchar(500);

-- Preserve handoffs already physically released before this workflow was introduced.
UPDATE order_delivery SET meeting_confirmed=true WHERE custody='TRANSFER_PENDING' AND released;

CREATE FUNCTION parcel_meeting_reset() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.custody<>'TRANSFER_PENDING' OR NEW.successor IS DISTINCT FROM OLD.successor THEN
   NEW.meeting_location:=NULL;
   NEW.meeting_at:=NULL;
   NEW.meeting_confirmed:=false;
   NEW.meeting_change_note:=NULL;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER parcel_meeting_reset BEFORE UPDATE ON order_delivery
 FOR EACH ROW EXECUTE FUNCTION parcel_meeting_reset();

DROP TRIGGER parcel_revision_change ON order_delivery;
CREATE TRIGGER parcel_revision_change BEFORE UPDATE OF status,custody,extended_until,explained,released,accepted,
 meeting_location,meeting_at,meeting_confirmed,meeting_change_note
 ON order_delivery FOR EACH ROW EXECUTE FUNCTION parcel_revision_change();
