CREATE TABLE commerce.global_user (
    id UUID PRIMARY KEY,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE commerce.external_identity (
    issuer TEXT COLLATE "C" NOT NULL CHECK (octet_length(issuer) BETWEEN 1 AND 2048),
    subject TEXT COLLATE "C" NOT NULL CHECK (octet_length(subject) BETWEEN 1 AND 255),
    user_id UUID NOT NULL REFERENCES commerce.global_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (issuer, subject)
);

CREATE INDEX external_identity_user_idx ON commerce.external_identity (user_id);

CREATE TABLE commerce.identity_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES commerce.global_user(id),
    action VARCHAR(16) NOT NULL CHECK (action IN ('PROVISIONED', 'SUSPENDED')),
    operator_name TEXT NOT NULL DEFAULT SESSION_USER,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX identity_audit_user_idx ON commerce.identity_audit (user_id, occurred_at);

-- An authorized operator verifies the issuer and subject externally before invoking this function.
CREATE FUNCTION commerce.provision_global_user(p_issuer TEXT, p_subject TEXT)
RETURNS UUID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $$
DECLARE
    global_id UUID;
BEGIN
    IF p_issuer IS NULL OR p_issuer NOT LIKE 'https://%' OR octet_length(p_issuer) > 2048
        OR p_subject IS NULL OR octet_length(p_subject) NOT BETWEEN 1 AND 255 THEN
        RAISE EXCEPTION 'Invalid OIDC identity' USING ERRCODE = '22023';
    END IF;

    -- Serialize provisioning of the same pair. The unique key is a second line of enforcement.
    PERFORM pg_advisory_xact_lock(hashtextextended(jsonb_build_array(p_issuer, p_subject)::text, 0));

    SELECT user_id INTO global_id
    FROM commerce.external_identity
    WHERE issuer = p_issuer AND subject = p_subject;

    IF FOUND THEN
        RETURN global_id;
    END IF;

    global_id := gen_random_uuid();
    INSERT INTO commerce.global_user (id, status) VALUES (global_id, 'ACTIVE');
    INSERT INTO commerce.external_identity (issuer, subject, user_id) VALUES (p_issuer, p_subject, global_id);
    INSERT INTO commerce.identity_audit (user_id, action) VALUES (global_id, 'PROVISIONED');
    RETURN global_id;
END;
$$;

CREATE FUNCTION commerce.suspend_global_user(p_user_id UUID)
RETURNS BOOLEAN
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $$
BEGIN
    UPDATE commerce.global_user
    SET status = 'SUSPENDED', updated_at = CURRENT_TIMESTAMP
    WHERE id = p_user_id AND status = 'ACTIVE';

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    INSERT INTO commerce.identity_audit (user_id, action) VALUES (p_user_id, 'SUSPENDED');
    RETURN TRUE;
END;
$$;

REVOKE EXECUTE ON FUNCTION commerce.provision_global_user(TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION commerce.suspend_global_user(UUID) FROM PUBLIC;
