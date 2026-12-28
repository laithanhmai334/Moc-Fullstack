-- Existing free-form details stay in contact, which is now the optional contact note.
ALTER TABLE supplier
  ADD COLUMN phone varchar(20) NOT NULL DEFAULT '',
  ADD COLUMN email varchar(254) NOT NULL DEFAULT '',
  ADD COLUMN address varchar(300) NOT NULL DEFAULT '';
