ALTER TABLE order_exchange_line
  ADD COLUMN second_replacement_product_id BIGINT REFERENCES product(id),
  ADD COLUMN second_replacement_product_name TEXT,
  ADD COLUMN second_replacement_unit_price BIGINT,
  ADD CONSTRAINT ck_exchange_second_replacement_snapshot CHECK (
    (second_replacement_product_id IS NULL AND second_replacement_product_name IS NULL
        AND second_replacement_unit_price IS NULL)
    OR (replacement_product_id IS NOT NULL AND second_replacement_product_id IS NOT NULL
        AND second_replacement_product_id <> replacement_product_id
        AND second_replacement_product_name IS NOT NULL
        AND second_replacement_unit_price IS NOT NULL AND second_replacement_unit_price > 0)
  );
