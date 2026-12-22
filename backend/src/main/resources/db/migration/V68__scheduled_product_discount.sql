ALTER TABLE product
  ADD COLUMN discount_starts_at timestamptz,
  ADD COLUMN discount_ends_at timestamptz,
  ADD CONSTRAINT product_discount_window CHECK (
    (discount_starts_at IS NULL AND discount_ends_at IS NULL) OR
    (discount_starts_at IS NOT NULL AND discount_ends_at IS NOT NULL
     AND discount_starts_at < discount_ends_at AND discount_percent > 0)
  );

-- Keep historical values on existing rows only.
ALTER TABLE product_advertisement ALTER COLUMN advertised_price DROP NOT NULL;

CREATE FUNCTION selling_price(p product) RETURNS bigint LANGUAGE sql STABLE AS $$
  SELECT CASE WHEN p.discount_starts_at IS NULL OR
    (p.discount_starts_at <= CURRENT_TIMESTAMP AND CURRENT_TIMESTAMP < p.discount_ends_at)
    THEN p.price ELSE p.list_price END
$$;
