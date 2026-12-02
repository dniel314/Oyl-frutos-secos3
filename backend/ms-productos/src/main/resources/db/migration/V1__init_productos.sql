-- ms-productos · base exclusiva oyl_productos
CREATE TABLE category (
    id   BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL UNIQUE
);

CREATE TABLE product (
    id           BIGSERIAL PRIMARY KEY,
    name         VARCHAR(255)  NOT NULL,
    category_id  BIGINT        NOT NULL REFERENCES category (id),
    description  VARCHAR(1000) NOT NULL,
    price        BIGINT        NOT NULL CHECK (price > 0),
    presentation VARCHAR(255)  NOT NULL,
    weight_grams INTEGER       NOT NULL,
    origin       VARCHAR(255)  NOT NULL,
    image_url    VARCHAR(255),
    stock        INTEGER       NOT NULL CHECK (stock >= 0),
    min_stock    INTEGER       NOT NULL,
    active       BOOLEAN       NOT NULL DEFAULT TRUE,
    qr_code      VARCHAR(255) UNIQUE,
    updated_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_product_category_id ON product (category_id);

CREATE TABLE stock_movement (
    id              BIGSERIAL PRIMARY KEY,
    local_id        VARCHAR(255) NOT NULL UNIQUE,
    product_id      BIGINT       NOT NULL REFERENCES product (id),
    type            VARCHAR(20)  NOT NULL,
    quantity        INTEGER      NOT NULL,
    resulting_stock INTEGER      NOT NULL,
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE TABLE store (
    id      BIGSERIAL PRIMARY KEY,
    name    VARCHAR(255)     NOT NULL,
    address VARCHAR(255)     NOT NULL,
    lat     DOUBLE PRECISION NOT NULL,
    lng     DOUBLE PRECISION NOT NULL,
    hours   VARCHAR(255)     NOT NULL,
    type    VARCHAR(20)      NOT NULL
);
