-- Rename NEXT to the next unused Flyway version before first application.
-- Existing descriptions stay plain; no HTML guessing or rewriting of old text.
ALTER TABLE product ALTER COLUMN description TYPE TEXT;
ALTER TABLE product ADD COLUMN description_format VARCHAR(10) NOT NULL DEFAULT 'plain';
ALTER TABLE product ADD CONSTRAINT ck_product_description_format CHECK(description_format IN ('plain','html'));
