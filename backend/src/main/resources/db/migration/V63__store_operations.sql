ALTER TABLE supplier ADD COLUMN contact varchar(200) NOT NULL DEFAULT '';
CREATE TABLE purchase_order (
 id bigserial PRIMARY KEY, request_key uuid UNIQUE NOT NULL,
 supplier_id bigint NOT NULL REFERENCES supplier, supplier_name text NOT NULL,
 due_date date NOT NULL, created_by bigint NOT NULL REFERENCES app_user,
 created_at timestamptz NOT NULL DEFAULT now(), cancelled boolean NOT NULL DEFAULT false,
 receipt_id bigint UNIQUE REFERENCES stock_receipt,
 CHECK (NOT cancelled OR receipt_id IS NULL)
);
CREATE TABLE purchase_line (
 purchase_id bigint REFERENCES purchase_order, product_id bigint REFERENCES product,
 name text NOT NULL, quantity integer NOT NULL CHECK(quantity>0), unit_cost bigint NOT NULL CHECK(unit_cost>0),
 PRIMARY KEY(purchase_id,product_id)
);
CREATE TABLE supplier_payment (
 reference varchar(100) PRIMARY KEY, purchase_id bigint NOT NULL REFERENCES purchase_order,
 amount bigint NOT NULL CHECK(amount>0), paid_by bigint NOT NULL REFERENCES app_user, paid_at timestamptz DEFAULT now() NOT NULL
);
CREATE INDEX payment_purchase ON supplier_payment(purchase_id);
CREATE TABLE stock_lot (
 id bigserial PRIMARY KEY, product_id bigint NOT NULL REFERENCES product, code text NOT NULL,
 receipt_id bigint REFERENCES stock_receipt, made date NOT NULL, expiry date NOT NULL CHECK(expiry>made),
 quantity integer NOT NULL CHECK(quantity>=0), unit_cost bigint NOT NULL CHECK(unit_cost>=0),
 UNIQUE(product_id,receipt_id)
);
ALTER TABLE stock_lot ADD COLUMN request_key uuid UNIQUE;
CREATE INDEX lot_fefo ON stock_lot(product_id,expiry,id);
CREATE FUNCTION sellable(pid bigint, physical integer) RETURNS integer LANGUAGE sql STABLE AS $$
 SELECT greatest(0,physical-coalesce(sum(quantity),0))::integer FROM stock_lot
 WHERE product_id=pid AND expiry < (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
$$;
CREATE TABLE stock_allocation (
 lot_id bigint REFERENCES stock_lot, order_id bigint REFERENCES shop_order, exchange_id bigint REFERENCES order_exchange,
 quantity integer NOT NULL CHECK(quantity>0), restored integer NOT NULL DEFAULT 0 CHECK(restored BETWEEN 0 AND quantity),
 CHECK(num_nonnulls(order_id,exchange_id)=1), UNIQUE(order_id,lot_id), UNIQUE(exchange_id,lot_id)
);
CREATE TABLE inventory_check (
 id bigserial PRIMARY KEY, product_id bigint NOT NULL REFERENCES product, lot_id bigint REFERENCES stock_lot,
 expected integer NOT NULL, actual integer NOT NULL CHECK(actual>=0), note text NOT NULL,
 checked_by bigint NOT NULL REFERENCES app_user, checked_at timestamptz NOT NULL DEFAULT now(), next_date date NOT NULL
);
CREATE INDEX check_history ON inventory_check(product_id,lot_id,id DESC);
ALTER TABLE order_item ADD COLUMN line_cost bigint, ADD COLUMN returned_good integer CHECK(returned_good BETWEEN 0 AND quantity);
CREATE TABLE promotion (
 code varchar(32) PRIMARY KEY, name text NOT NULL, starts date NOT NULL, ends date NOT NULL CHECK(ends>=starts),
 percent boolean NOT NULL, value bigint NOT NULL CHECK(value>0 AND (NOT percent OR value<=100)),
 minimum bigint NOT NULL CHECK(minimum>=0), ceiling bigint NOT NULL CHECK(ceiling>=0),
 quota integer NOT NULL CHECK(quota>0), enabled boolean NOT NULL DEFAULT true
);
ALTER TABLE shop_order ADD COLUMN promo_code varchar(32) REFERENCES promotion, ADD COLUMN promo_discount bigint;
CREATE INDEX promo_uses ON shop_order(promo_code) WHERE status<>'CANCELLED';
CREATE TABLE operating_expense (
 id bigserial PRIMARY KEY, request_key uuid UNIQUE NOT NULL, incurred date NOT NULL,
 category text NOT NULL, amount bigint NOT NULL CHECK(amount>0), note text NOT NULL,
 created_by bigint NOT NULL REFERENCES app_user, created_at timestamptz NOT NULL DEFAULT now()
);
