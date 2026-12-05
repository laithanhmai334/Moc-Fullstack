ALTER TABLE product ADD COLUMN gallery_image_urls TEXT[];

CREATE INDEX idx_visible_review_product ON verified_order_review(product_id, created_at DESC, order_id DESC)
WHERE visible;
