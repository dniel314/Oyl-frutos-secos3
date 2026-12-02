-- ms-ventas · base exclusiva oyl_ventas (los productos y usuarios se referencian por id, sin FK entre bases)
CREATE TABLE orders (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT       NOT NULL,
    customer_name    VARCHAR(255) NOT NULL,
    order_number     VARCHAR(30)  NOT NULL,
    status           VARCHAR(30)  NOT NULL,
    subtotal         BIGINT       NOT NULL,
    shipping         BIGINT       NOT NULL,
    total            BIGINT       NOT NULL,
    delivery_mode    VARCHAR(20)  NOT NULL,
    delivery_address VARCHAR(255),
    created_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_orders_user_id ON orders (user_id);

CREATE TABLE order_item (
    id         BIGSERIAL PRIMARY KEY,
    order_id   BIGINT       NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id BIGINT       NOT NULL,
    name       VARCHAR(255) NOT NULL,
    unit_price BIGINT       NOT NULL,
    quantity   INTEGER      NOT NULL CHECK (quantity > 0)
);
CREATE INDEX idx_order_item_order_id ON order_item (order_id);
