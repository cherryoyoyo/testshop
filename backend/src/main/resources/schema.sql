CREATE TABLE IF NOT EXISTS stores (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, slug VARCHAR(60) UNIQUE NOT NULL,
 name VARCHAR(100) NOT NULL, description VARCHAR(400) NOT NULL, bank VARCHAR(500) NOT NULL
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS accounts (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, username VARCHAR(100) UNIQUE,
 password_hash VARCHAR(100), line_sub VARCHAR(100) UNIQUE,
 name VARCHAR(100) NOT NULL, platform BOOLEAN NOT NULL DEFAULT FALSE
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS memberships (
 store_id BIGINT NOT NULL REFERENCES stores(id), account_id BIGINT NOT NULL REFERENCES accounts(id),
 PRIMARY KEY (store_id, account_id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS products (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, store_id BIGINT NOT NULL REFERENCES stores(id),
 name VARCHAR(120) NOT NULL, description TEXT NOT NULL, photo VARCHAR(1500) NOT NULL,
 active BOOLEAN NOT NULL DEFAULT TRUE, revision INT NOT NULL DEFAULT 0, INDEX (store_id, active)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS variants (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, product_id BIGINT NOT NULL REFERENCES products(id),
 name VARCHAR(100) NOT NULL, price INT NOT NULL, stock INT NOT NULL,
 active BOOLEAN NOT NULL DEFAULT TRUE, INDEX (product_id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS orders (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, store_id BIGINT NOT NULL REFERENCES stores(id),
 account_id BIGINT NOT NULL REFERENCES accounts(id), request_key VARCHAR(36) NOT NULL,
 recipient VARCHAR(100) NOT NULL, phone VARCHAR(32) NOT NULL, email VARCHAR(254) NOT NULL,
 pickup_code VARCHAR(32) NOT NULL, pickup_name VARCHAR(100) NOT NULL, pickup_address VARCHAR(250) NOT NULL,
 status VARCHAR(20) NOT NULL, total BIGINT NOT NULL, received BIGINT NOT NULL DEFAULT 0,
 revision INT NOT NULL DEFAULT 0, created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE (account_id, request_key), INDEX (store_id, created_at), INDEX (account_id, store_id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS order_items (
 order_id BIGINT NOT NULL REFERENCES orders(id), variant_id BIGINT NOT NULL REFERENCES variants(id),
 product_name VARCHAR(120) NOT NULL, variant_name VARCHAR(100) NOT NULL, quantity INT NOT NULL,
 unit_price INT NOT NULL, PRIMARY KEY (order_id, variant_id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS notices (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, order_id BIGINT NOT NULL REFERENCES orders(id),
 email VARCHAR(254) NOT NULL, body TEXT NOT NULL, state VARCHAR(20) NOT NULL DEFAULT 'pending',
 INDEX (state, id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS order_updates (
 order_id BIGINT NOT NULL, audience VARCHAR(8) NOT NULL, revision INT NOT NULL,
 PRIMARY KEY (order_id, audience), FOREIGN KEY (order_id) REFERENCES orders(id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS order_update_reads (
 order_id BIGINT NOT NULL, audience VARCHAR(8) NOT NULL, account_id BIGINT NOT NULL, revision INT NOT NULL,
 PRIMARY KEY (order_id, audience, account_id),
 FOREIGN KEY (order_id, audience) REFERENCES order_updates(order_id, audience),
 FOREIGN KEY (account_id) REFERENCES accounts(id)
) CHARACTER SET utf8mb4;

INSERT IGNORE INTO order_updates(order_id, audience, revision)
 SELECT id, 'merchant', revision FROM orders WHERE status='PLACED';

CREATE TABLE IF NOT EXISTS store_branding (
 store_id BIGINT PRIMARY KEY, logo VARCHAR(1500) NOT NULL,
 FOREIGN KEY (store_id) REFERENCES stores(id)
) CHARACTER SET utf8mb4;
CREATE TABLE IF NOT EXISTS store_palettes (
 store_id BIGINT PRIMARY KEY, palette VARCHAR(20) NOT NULL,
 FOREIGN KEY (store_id) REFERENCES stores(id)
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS demo_seed_runs (
 seed_key VARCHAR(80) PRIMARY KEY
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS order_item_media (
 order_id BIGINT NOT NULL, variant_id BIGINT NOT NULL,
 photo VARCHAR(1500) NOT NULL, description TEXT NOT NULL,
 PRIMARY KEY (order_id,variant_id),
 FOREIGN KEY (order_id,variant_id) REFERENCES order_items(order_id,variant_id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS platform_line_grants (
 line_sub VARCHAR(33) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS store_manager_invites (
 token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 store_id BIGINT NOT NULL, line_sub VARCHAR(33) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 inviter_id BIGINT NOT NULL, expires_at TIMESTAMP NOT NULL, accepted_at TIMESTAMP NULL,
 FOREIGN KEY (store_id) REFERENCES stores(id) ON DELETE CASCADE,
 FOREIGN KEY (inviter_id) REFERENCES accounts(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS store_manager_invite_requests (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 account_id BIGINT NOT NULL,
 UNIQUE (token, account_id),
 FOREIGN KEY (token) REFERENCES store_manager_invites(token) ON DELETE CASCADE,
 FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
