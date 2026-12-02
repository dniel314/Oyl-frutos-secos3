-- ms-notificaciones · base exclusiva oyl_notificaciones
CREATE TABLE notification (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT       NOT NULL,
    type         VARCHAR(30)  NOT NULL,
    title        VARCHAR(255) NOT NULL,
    message      VARCHAR(500) NOT NULL,
    target_route VARCHAR(255),
    target_id    BIGINT,
    is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_notification_user_id ON notification (user_id);

CREATE TABLE device_token (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    token      VARCHAR(512) NOT NULL UNIQUE,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
