-- Requires the existing category/category_id migrations and V5 import tables.
ALTER TABLE product ALTER COLUMN ingredients TYPE TEXT;
ALTER TABLE product ADD COLUMN image_url VARCHAR(2000);
