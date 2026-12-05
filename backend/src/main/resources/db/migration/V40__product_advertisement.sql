CREATE TABLE product_advertisement (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  product_id BIGINT NOT NULL REFERENCES product(id),
  advertised_price BIGINT NOT NULL CHECK (advertised_price BETWEEN 1 AND 9007199254740991),
  starts_at TIMESTAMPTZ NOT NULL,
  ends_at TIMESTAMPTZ NOT NULL,
  CHECK (ends_at > starts_at)
);

CREATE INDEX idx_product_advertisement_schedule ON product_advertisement (starts_at DESC, id DESC);
