CREATE TABLE commerce.spring_session (
    PRIMARY_ID CHAR(36) NOT NULL,
    SESSION_ID CHAR(36) NOT NULL,
    CREATION_TIME BIGINT NOT NULL,
    LAST_ACCESS_TIME BIGINT NOT NULL,
    MAX_INACTIVE_INTERVAL INT NOT NULL,
    EXPIRY_TIME BIGINT NOT NULL,
    PRINCIPAL_NAME VARCHAR(100),
    CONSTRAINT spring_session_pk PRIMARY KEY (PRIMARY_ID)
);

CREATE UNIQUE INDEX spring_session_ix1 ON commerce.spring_session (SESSION_ID);
CREATE INDEX spring_session_ix2 ON commerce.spring_session (EXPIRY_TIME);
CREATE INDEX spring_session_ix3 ON commerce.spring_session (PRINCIPAL_NAME);

CREATE TABLE commerce.spring_session_attributes (
    SESSION_PRIMARY_ID CHAR(36) NOT NULL,
    ATTRIBUTE_NAME VARCHAR(200) NOT NULL,
    ATTRIBUTE_BYTES BYTEA NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (SESSION_PRIMARY_ID)
        REFERENCES commerce.spring_session (PRIMARY_ID) ON DELETE CASCADE
);

CREATE TABLE commerce.oidc_transaction (
    state_hash VARCHAR(64) PRIMARY KEY CHECK (state_hash COLLATE "C" ~ '^[0-9a-f]{64}$'),
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX oidc_transaction_expiry_idx ON commerce.oidc_transaction (expires_at);
