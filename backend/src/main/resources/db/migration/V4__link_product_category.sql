-- Bổ sung danh mục từ dữ liệu sản phẩm cũ nếu còn thiếu.
INSERT INTO category (name)
SELECT DISTINCT p.category
FROM product p
WHERE NOT EXISTS (
  SELECT 1
  FROM category c
  WHERE c.name = p.category
);

-- Thêm cột tham chiếu.
ALTER TABLE product
  ADD COLUMN category_id BIGINT;

-- Chuyển tên danh mục cũ sang ID tương ứng.
UPDATE product
SET category_id = (
  SELECT c.id
  FROM category c
  WHERE c.name = product.category
);

-- Bắt buộc sản phẩm thuộc một danh mục tồn tại.
ALTER TABLE product
  ALTER COLUMN category_id SET NOT NULL;

ALTER TABLE product
  ADD CONSTRAINT fk_product_category
    FOREIGN KEY (category_id) REFERENCES category(id);

CREATE INDEX idx_product_category
  ON product(category_id);

-- Dữ liệu đã chuyển xong nên bỏ cột tên cũ.
ALTER TABLE product
DROP COLUMN category;
