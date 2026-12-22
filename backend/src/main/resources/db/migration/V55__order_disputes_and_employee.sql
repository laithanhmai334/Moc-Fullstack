ALTER TABLE app_user DROP CONSTRAINT app_user_role_check;
ALTER TABLE app_user ADD CONSTRAINT app_user_role_check
 CHECK (role IN ('CUSTOMER','ADMIN','SHIPPER','EMPLOYEE'));
ALTER TABLE order_delivery DROP CONSTRAINT order_delivery_failure_kind_check;
ALTER TABLE order_delivery ADD CONSTRAINT order_delivery_failure_kind_check
 CHECK (failure_kind IN ('SHIPPER_UNABLE','SHIPPER_ACCIDENT','CUSTOMER_RESCHEDULED','CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED'));

CREATE TABLE order_dispute (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 order_id BIGINT NOT NULL REFERENCES shop_order(id),
 kind TEXT NOT NULL CHECK (kind IN ('PAYMENT','REFUND','NOT_RECEIVED','DELIVERY_FAULT')),
 state TEXT NOT NULL DEFAULT 'OPEN'
   CHECK (state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND','APPROVED','REJECTED','REFUNDED')),
 note VARCHAR(500) NOT NULL,
 subject_id BIGINT REFERENCES app_user(id),
 fault_role TEXT CHECK (fault_role IN ('CUSTOMER','SHIPPER','EMPLOYEE')),
 delivery_key VARCHAR(36),
 bank_name VARCHAR(100),
 account_number VARCHAR(34),
 account_name VARCHAR(100),
 decision_note VARCHAR(500),
 decided_by BIGINT REFERENCES app_user(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX order_dispute_order_idx ON order_dispute(order_id,id DESC);
CREATE UNIQUE INDEX order_dispute_active_kind_idx ON order_dispute(order_id,kind)
 WHERE kind<>'DELIVERY_FAULT' AND state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND');
CREATE UNIQUE INDEX order_dispute_delivery_idx ON order_dispute(order_id,kind,delivery_key)
 WHERE delivery_key IS NOT NULL;

CREATE TABLE order_dispute_evidence (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 dispute_id BIGINT NOT NULL REFERENCES order_dispute(id),
 actor_id BIGINT REFERENCES app_user(id),
 source TEXT NOT NULL CHECK (source IN ('CUSTOMER','STAFF','DECISION','DELIVERY')),
 note VARCHAR(500) NOT NULL,
 content BYTEA CHECK (octet_length(content) BETWEEN 1 AND 5242880),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX order_dispute_evidence_idx ON order_dispute_evidence(dispute_id,id);

CREATE TABLE order_fault (
 dispute_id BIGINT PRIMARY KEY REFERENCES order_dispute(id),
 user_id BIGINT REFERENCES app_user(id),
 role TEXT NOT NULL CHECK (role IN ('CUSTOMER','SHIPPER','EMPLOYEE')),
 recorded_by BIGINT NOT NULL REFERENCES app_user(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 CHECK (user_id IS NOT NULL OR role='CUSTOMER')
);
