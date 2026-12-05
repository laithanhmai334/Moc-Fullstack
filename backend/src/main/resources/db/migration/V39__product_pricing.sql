ALTER TABLE product RENAME COLUMN price TO list_price;
ALTER TABLE product
  ADD COLUMN cost_price BIGINT CHECK (cost_price >= 0),
  ADD COLUMN discount_percent INTEGER NOT NULL DEFAULT 0 CHECK (discount_percent BETWEEN 0 AND 99);

UPDATE product SET cost_price = FLOOR(list_price::numeric * 0.70)::bigint;
ALTER TABLE product ALTER COLUMN cost_price SET NOT NULL;

ALTER TABLE product ADD COLUMN price BIGINT GENERATED ALWAYS AS
  (GREATEST(1, ROUND(list_price::numeric * (100 - discount_percent) / 100)::bigint)) STORED;

DROP INDEX idx_catalog_active_price;
CREATE INDEX idx_catalog_active_price ON product (price, id) WHERE active;
