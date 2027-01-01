-- Push registration tokens (FCM) for users' devices.
CREATE TABLE device_tokens (id VARCHAR(36) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, token VARCHAR(512) NOT NULL, platform VARCHAR(10) NOT NULL, created_at TIMESTAMP NOT NULL, last_seen_at TIMESTAMP NOT NULL);

ALTER TABLE device_tokens ADD CONSTRAINT device_tokens_token_unique UNIQUE (token);

CREATE INDEX device_tokens_user_id ON device_tokens (user_id);
