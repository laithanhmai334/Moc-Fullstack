-- Set only for supplementary shifts added by an admin. The note stores the reason.
ALTER TABLE staff_shift ADD COLUMN added_by bigint REFERENCES app_user(id);
