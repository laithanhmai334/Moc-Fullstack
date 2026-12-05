ALTER TABLE order_exchange_line
  ADD COLUMN source_exchange_id BIGINT REFERENCES order_exchange(id),
  ADD COLUMN id BIGINT GENERATED ALWAYS AS IDENTITY,
  ADD CHECK (source_exchange_id < exchange_id);

ALTER TABLE order_exchange_line
  DROP CONSTRAINT order_exchange_line_pkey,
  ADD PRIMARY KEY (id),
  ADD UNIQUE NULLS NOT DISTINCT (exchange_id, product_id, source_exchange_id);
