CREATE TABLE staff_profile (
  user_id bigint PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
  role varchar(12) NOT NULL CHECK (role IN ('SHIPPER','EMPLOYEE')),
  birth_date date NOT NULL,
  citizen_id varchar(12) NOT NULL CHECK (citizen_id ~ '^[0-9]{12}$'),
  tax_code varchar(14) NOT NULL,
  bank_name varchar(100) NOT NULL,
  bank_account varchar(32) NOT NULL,
  account_holder varchar(120) NOT NULL,
  position_name varchar(100) NOT NULL,
  access_note varchar(300) NOT NULL DEFAULT '',
  status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','RETURNED')),
  revision bigint NOT NULL DEFAULT 1,
  submitted_at timestamptz NOT NULL DEFAULT now(),
  reviewed_by bigint REFERENCES app_user(id),
  reviewed_at timestamptz,
  feedback varchar(500),
  CHECK (status <> 'APPROVED' OR (reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL))
);

CREATE TABLE staff_shift (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id bigint NOT NULL REFERENCES staff_profile(user_id) ON DELETE CASCADE,
  work_date date NOT NULL,
  starts time NOT NULL,
  ends time NOT NULL,
  note varchar(200) NOT NULL DEFAULT '',
  clock_in timestamptz,
  clock_out timestamptz,
  leave_status varchar(10) CHECK (leave_status IN ('PENDING','APPROVED','REJECTED')),
  leave_reason varchar(300),
  leave_reviewer bigint REFERENCES app_user(id),
  CHECK (starts < ends),
  CHECK (clock_out IS NULL OR (clock_in IS NOT NULL AND clock_out >= clock_in)),
  UNIQUE(user_id,work_date,starts)
);
CREATE INDEX staff_shift_day ON staff_shift(work_date,user_id);

-- A fresh grant always requires a new decision. Preserve attendance history.
CREATE FUNCTION reset_staff_review() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  UPDATE staff_profile SET status='RETURNED',feedback='Vui lòng gửi lại hồ sơ sau khi thay đổi vai trò.',
    reviewed_at=NULL,reviewed_by=NULL,revision=revision+1 WHERE user_id=NEW.id;
  RETURN NEW;
END;
$$;
CREATE TRIGGER reset_staff_review AFTER UPDATE OF role ON app_user
  FOR EACH ROW WHEN (OLD.role IS DISTINCT FROM NEW.role) EXECUTE FUNCTION reset_staff_review();

CREATE VIEW eligible_staff AS
  SELECT u.id,u.role,u.name,u.email FROM app_user u JOIN staff_profile p
    ON p.user_id=u.id AND p.role=u.role
  WHERE u.enabled AND p.status='APPROVED';
