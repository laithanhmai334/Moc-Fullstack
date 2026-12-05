ALTER TABLE order_exchange_line
  ADD COLUMN replacement_product_id BIGINT REFERENCES product(id),
  ADD COLUMN replacement_product_name TEXT,
  ADD COLUMN replacement_unit_price BIGINT,
  ADD CONSTRAINT ck_exchange_replacement_snapshot CHECK (
    (replacement_product_id IS NULL AND replacement_product_name IS NULL AND replacement_unit_price IS NULL)
    OR (replacement_product_id IS NOT NULL AND replacement_product_name IS NOT NULL
        AND replacement_unit_price IS NOT NULL AND replacement_unit_price > 0)
  );
