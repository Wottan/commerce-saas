CREATE TABLE commerce.tenant (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL CHECK (name ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE commerce.store (
    tenant_id uuid NOT NULL REFERENCES commerce.tenant(id),
    id uuid NOT NULL,
    code varchar(32) COLLATE "C" NOT NULL CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{0,31}$'),
    name varchar(120) NOT NULL CHECK (name ~ '[^[:space:]]'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, id),
    CONSTRAINT store_tenant_code_key UNIQUE (tenant_id, code)
);

CREATE TABLE commerce.tenant_membership (
    tenant_id uuid NOT NULL REFERENCES commerce.tenant(id),
    user_id uuid NOT NULL REFERENCES commerce.global_user(id),
    role varchar(6) NOT NULL CHECK (role IN ('ADMIN', 'MEMBER')),
    status varchar(7) NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, user_id)
);

CREATE INDEX tenant_membership_user_idx ON commerce.tenant_membership (user_id, status, tenant_id);
CREATE INDEX tenant_membership_active_admin_idx ON commerce.tenant_membership (tenant_id, user_id)
    WHERE role = 'ADMIN' AND status = 'ACTIVE';

CREATE TABLE commerce.tenant_access_audit (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id uuid NOT NULL REFERENCES commerce.tenant(id),
    actor_user_id uuid REFERENCES commerce.global_user(id),
    operator_name text,
    target_user_id uuid REFERENCES commerce.global_user(id),
    store_id uuid,
    action varchar(24) NOT NULL CHECK (action IN (
        'PROVISIONED', 'MEMBERSHIP_ASSIGNED', 'MEMBERSHIP_REVOKED', 'STORE_CREATED', 'STORE_UPDATED')),
    previous_role varchar(6) CHECK (previous_role IN ('ADMIN', 'MEMBER')),
    previous_status varchar(7) CHECK (previous_status IN ('ACTIVE', 'REVOKED')),
    resulting_role varchar(6) CHECK (resulting_role IN ('ADMIN', 'MEMBER')),
    resulting_status varchar(7) CHECK (resulting_status IN ('ACTIVE', 'REVOKED')),
    occurred_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store(tenant_id, id),
    CHECK ((actor_user_id IS NULL) <> (operator_name IS NULL)),
    CHECK (CASE WHEN action IN ('STORE_CREATED', 'STORE_UPDATED') THEN
        store_id IS NOT NULL AND target_user_id IS NULL AND actor_user_id IS NOT NULL
        AND previous_role IS NULL AND previous_status IS NULL AND resulting_role IS NULL AND resulting_status IS NULL
        ELSE store_id IS NULL AND target_user_id IS NOT NULL
        AND resulting_role IS NOT NULL AND resulting_status IS NOT NULL END)
);

CREATE INDEX tenant_access_audit_tenant_idx ON commerce.tenant_access_audit (tenant_id, occurred_at, id);
