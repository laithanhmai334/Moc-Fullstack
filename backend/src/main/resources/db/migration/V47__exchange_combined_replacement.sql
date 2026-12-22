ALTER TABLE order_exchange_line
  ADD COLUMN replacement_quantity INTEGER,
  ADD CONSTRAINT ck_exchange_combined_replacement CHECK (
    replacement_quantity IS NULL OR (
      second_replacement_product_id IS NULL AND (
        (replacement_quantity = 0 AND replacement_product_id IS NULL)
        OR (replacement_quantity = 1 AND replacement_product_id IS NOT NULL)
      )
    )
  );
