-- Baseline schema: every table as first defined by the Exposed objects in each service module.
-- Generated from SchemaUtils.createStatements against PostgreSQL, then kept by hand.

CREATE TABLE users (id VARCHAR(36) PRIMARY KEY, phone VARCHAR(15) NULL, email VARCHAR(255) NULL, "name" VARCHAR(100) NULL, avatar_url TEXT NULL, "role" VARCHAR(20) NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL);

ALTER TABLE users ADD CONSTRAINT users_phone_unique UNIQUE (phone);

CREATE TABLE refresh_tokens (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, token_hash VARCHAR(255) NOT NULL, expires_at TIMESTAMP NOT NULL, created_at TIMESTAMP NOT NULL, CONSTRAINT fk_refresh_tokens_user_id__id FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX refresh_tokens_user_id ON refresh_tokens (user_id);

CREATE TABLE sso_identities (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, provider VARCHAR(20) NOT NULL, subject VARCHAR(255) NOT NULL, email VARCHAR(255) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, CONSTRAINT fk_sso_identities_user_id__id FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE ON UPDATE RESTRICT);

ALTER TABLE sso_identities ADD CONSTRAINT uq_sso_identities_provider_subject UNIQUE (provider, subject);

CREATE INDEX ix_sso_identities_user_provider ON sso_identities (user_id, provider);

CREATE TABLE addresses (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, "label" VARCHAR(50) NOT NULL, line1 VARCHAR(255) NOT NULL, line2 VARCHAR(255) NULL, city VARCHAR(100) NOT NULL, "state" VARCHAR(100) NOT NULL, postal_code VARCHAR(20) NOT NULL, country VARCHAR(2) NOT NULL, latitude DOUBLE PRECISION NULL, longitude DOUBLE PRECISION NULL, is_default BOOLEAN DEFAULT FALSE NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, CONSTRAINT fk_addresses_user_id__id FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX addresses_user_id ON addresses (user_id);

CREATE TABLE restaurants (id VARCHAR(36) PRIMARY KEY, owner_id VARCHAR(36) NOT NULL, "name" VARCHAR(150) NOT NULL, description TEXT NULL, cuisines VARCHAR(500) DEFAULT '' NOT NULL, phone VARCHAR(20) NULL, line1 VARCHAR(255) NOT NULL, city VARCHAR(100) NOT NULL, "state" VARCHAR(100) NOT NULL, postal_code VARCHAR(20) NOT NULL, country VARCHAR(2) NOT NULL, latitude DOUBLE PRECISION NULL, longitude DOUBLE PRECISION NULL, image_url TEXT NULL, rating DOUBLE PRECISION DEFAULT 0.0 NOT NULL, rating_count INT DEFAULT 0 NOT NULL, delivery_fee INT DEFAULT 0 NOT NULL, min_order INT DEFAULT 0 NOT NULL, prep_time_mins INT DEFAULT 0 NOT NULL, enabled BOOLEAN DEFAULT TRUE NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL);

CREATE INDEX restaurants_owner_id ON restaurants (owner_id);

CREATE TABLE restaurant_hours (id VARCHAR(36) PRIMARY KEY, restaurant_id VARCHAR(36) NOT NULL, day_of_week INT NOT NULL, opens_at INT NOT NULL, closes_at INT NOT NULL, CONSTRAINT fk_restaurant_hours_restaurant_id__id FOREIGN KEY (restaurant_id) REFERENCES restaurants(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX restaurant_hours_restaurant_id ON restaurant_hours (restaurant_id);

ALTER TABLE restaurant_hours ADD CONSTRAINT uq_restaurant_hours_restaurant_day UNIQUE (restaurant_id, day_of_week);

CREATE TABLE menu_categories (id VARCHAR(36) PRIMARY KEY, restaurant_id VARCHAR(36) NOT NULL, "name" VARCHAR(100) NOT NULL, sort_order INT DEFAULT 0 NOT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, CONSTRAINT fk_menu_categories_restaurant_id__id FOREIGN KEY (restaurant_id) REFERENCES restaurants(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX menu_categories_restaurant_id ON menu_categories (restaurant_id);

CREATE TABLE menu_items (id VARCHAR(36) PRIMARY KEY, category_id VARCHAR(36) NOT NULL, restaurant_id VARCHAR(36) NOT NULL, "name" VARCHAR(150) NOT NULL, description TEXT NULL, price_amount INT NOT NULL, currency VARCHAR(3) DEFAULT 'INR' NOT NULL, is_veg BOOLEAN DEFAULT FALSE NOT NULL, is_available BOOLEAN DEFAULT TRUE NOT NULL, image_url TEXT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, CONSTRAINT fk_menu_items_category_id__id FOREIGN KEY (category_id) REFERENCES menu_categories(id) ON DELETE CASCADE ON UPDATE RESTRICT, CONSTRAINT fk_menu_items_restaurant_id__id FOREIGN KEY (restaurant_id) REFERENCES restaurants(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX menu_items_category_id ON menu_items (category_id);

CREATE INDEX menu_items_restaurant_id ON menu_items (restaurant_id);

CREATE TABLE reviews (id VARCHAR(36) PRIMARY KEY, restaurant_id VARCHAR(36) NOT NULL, user_id VARCHAR(36) NOT NULL, rating INT NOT NULL, "comment" TEXT NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL, CONSTRAINT fk_reviews_restaurant_id__id FOREIGN KEY (restaurant_id) REFERENCES restaurants(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX reviews_restaurant_id ON reviews (restaurant_id);

CREATE INDEX reviews_user_id ON reviews (user_id);

ALTER TABLE reviews ADD CONSTRAINT uq_reviews_restaurant_user UNIQUE (restaurant_id, user_id);

CREATE TABLE carts (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, restaurant_id VARCHAR(36) NULL, updated_at TIMESTAMP NOT NULL);

ALTER TABLE carts ADD CONSTRAINT uq_carts_user UNIQUE (user_id);

CREATE TABLE cart_items (id VARCHAR(36) PRIMARY KEY, cart_id VARCHAR(36) NOT NULL, menu_item_id VARCHAR(36) NOT NULL, "name" VARCHAR(150) NOT NULL, unit_price_amount INT NOT NULL, currency VARCHAR(3) DEFAULT 'INR' NOT NULL, quantity INT NOT NULL, CONSTRAINT fk_cart_items_cart_id__id FOREIGN KEY (cart_id) REFERENCES carts(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX cart_items_cart_id ON cart_items (cart_id);

ALTER TABLE cart_items ADD CONSTRAINT uq_cart_items_cart_menu_item UNIQUE (cart_id, menu_item_id);

CREATE TABLE orders (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, restaurant_id VARCHAR(36) NOT NULL, address_id VARCHAR(36) NULL, subtotal_amount INT NOT NULL, delivery_fee_amount INT NOT NULL, total_amount INT NOT NULL, currency VARCHAR(3) DEFAULT 'INR' NOT NULL, status VARCHAR(20) NOT NULL, placed_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL);

CREATE INDEX orders_user_id ON orders (user_id);

CREATE INDEX orders_restaurant_id ON orders (restaurant_id);

CREATE TABLE order_items (id VARCHAR(36) PRIMARY KEY, order_id VARCHAR(36) NOT NULL, menu_item_id VARCHAR(36) NOT NULL, "name" VARCHAR(150) NOT NULL, unit_price_amount INT NOT NULL, currency VARCHAR(3) DEFAULT 'INR' NOT NULL, quantity INT NOT NULL, line_total_amount INT NOT NULL, CONSTRAINT fk_order_items_order_id__id FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE ON UPDATE RESTRICT);

CREATE INDEX order_items_order_id ON order_items (order_id);

CREATE TABLE notifications (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, "type" VARCHAR(30) NOT NULL, channel VARCHAR(10) NOT NULL, title VARCHAR(150) NOT NULL, body VARCHAR(500) NOT NULL, recipient VARCHAR(255) NULL, status VARCHAR(10) NOT NULL, is_read BOOLEAN DEFAULT FALSE NOT NULL, created_at TIMESTAMP NOT NULL, sent_at TIMESTAMP NULL);

CREATE INDEX notifications_user_id ON notifications (user_id);

CREATE TABLE tracking_sessions (order_id VARCHAR(36) PRIMARY KEY, customer_id VARCHAR(36) NOT NULL, courier_id VARCHAR(36) NULL, status VARCHAR(30) NOT NULL, lat DOUBLE PRECISION NULL, lng DOUBLE PRECISION NULL, location_updated_at TIMESTAMP NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL);

CREATE INDEX tracking_sessions_customer_id ON tracking_sessions (customer_id);

CREATE TABLE payments (id VARCHAR(36) PRIMARY KEY, order_id VARCHAR(36) NOT NULL, user_id VARCHAR(36) NOT NULL, amount INT NOT NULL, currency VARCHAR(3) DEFAULT 'INR' NOT NULL, status VARCHAR(20) NOT NULL, gateway_order_id VARCHAR(64) NULL, gateway_payment_id VARCHAR(64) NULL, created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL);

CREATE INDEX payments_order_id ON payments (order_id);

CREATE INDEX payments_user_id ON payments (user_id);
