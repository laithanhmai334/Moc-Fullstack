ALTER TABLE cod_handover_event
  DROP CONSTRAINT cod_handover_event_status_check,
  ADD CONSTRAINT ck_cod_handover_status
    CHECK (status IN ('SUBMITTED', 'DISCREPANCY', 'RECEIVED', 'ADJUSTED')),
  ADD CONSTRAINT ck_cod_handover_adjustment_note
    CHECK (status <> 'ADJUSTED' OR length(trim(note)) > 0);
