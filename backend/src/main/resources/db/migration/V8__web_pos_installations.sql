-- US-004.3. Roles are provisioned before Flyway, as in V6 and V7.
DO $$
DECLARE
    role_name text;
BEGIN
    FOREACH role_name IN ARRAY ARRAY['commerce_pos_reader', 'commerce_pos_writer', 'commerce_pos_registry',
            'commerce_pos_session_guard', 'commerce_pos_cash_guard'] LOOP
        IF NOT EXISTS (SELECT FROM pg_roles r WHERE r.rolname = role_name
                AND NOT (r.rolcanlogin OR r.rolsuper OR r.rolcreaterole OR r.rolcreatedb
                    OR r.rolreplication OR r.rolbypassrls))
            OR NOT EXISTS (SELECT FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.roleid
                WHERE r.rolname = role_name AND m.member = current_user::regrole
                    AND m.set_option AND NOT (m.admin_option OR m.inherit_option))
            OR EXISTS (SELECT FROM pg_auth_members m JOIN pg_roles r ON r.oid IN (m.member, m.roleid)
                WHERE r.rolname = role_name
                    AND (m.member <> current_user::regrole OR m.admin_option OR m.inherit_option OR NOT m.set_option))
        THEN
            RAISE EXCEPTION 'Invalid or missing POS internal role %', role_name;
        END IF;
    END LOOP;
END;
$$;

CREATE TABLE commerce.pos_installation (
    id uuid PRIMARY KEY,
    lifecycle_generation bigint NOT NULL CHECK (lifecycle_generation > 0),
    credential_generation bigint NOT NULL CHECK (credential_generation > 0),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    key_sha256 bytea NOT NULL CHECK (octet_length(key_sha256) = 32),
    revoke_reason text CHECK (revoke_reason IN ('LOST', 'COMPROMISED', 'CREDENTIAL_REPLACEMENT', 'RETIRED', 'OTHER', 'TRANSFER')),
    closed boolean GENERATED ALWAYS AS (coalesce(revoke_reason IN ('LOST', 'COMPROMISED', 'CREDENTIAL_REPLACEMENT'), false)) STORED,
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store(tenant_id, id)
);

CREATE TABLE commerce.pos_installation_key (
    key_sha256 bytea PRIMARY KEY CHECK (octet_length(key_sha256) = 32),
    installation_id uuid NOT NULL REFERENCES commerce.pos_installation(id),
    generation bigint NOT NULL CHECK (generation > 0),
    public_key bytea NOT NULL CHECK (octet_length(public_key) = 65 AND get_byte(public_key, 0) = 4),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    retired_at timestamptz,
    UNIQUE (installation_id, generation),
    UNIQUE (installation_id, generation, key_sha256),
    CHECK (key_sha256 = sha256(public_key))
);

ALTER TABLE commerce.pos_installation ADD CONSTRAINT pos_installation_current_key
    FOREIGN KEY (id, credential_generation, key_sha256)
    REFERENCES commerce.pos_installation_key(installation_id, generation, key_sha256)
    DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE commerce.pos_terminal (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    installation_id uuid NOT NULL REFERENCES commerce.pos_installation(id),
    cash_register_id uuid,
    name text COLLATE "C" NOT NULL CHECK (char_length(name) BETWEEN 1 AND 120),
    state text NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING', 'AUTHORIZED', 'REVOKED')),
    key_sha256 bytea NOT NULL,
    credential_generation bigint NOT NULL,
    lifecycle_generation bigint NOT NULL CHECK (lifecycle_generation > 0),
    revision bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    revoke_reason text CHECK (revoke_reason IN ('LOST', 'COMPROMISED', 'CREDENTIAL_REPLACEMENT', 'RETIRED', 'OTHER', 'TRANSFER')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store(tenant_id, id),
    FOREIGN KEY (tenant_id, store_id, cash_register_id) REFERENCES commerce.store_cash_register(tenant_id, store_id, id),
    FOREIGN KEY (installation_id, credential_generation, key_sha256)
        REFERENCES commerce.pos_installation_key(installation_id, generation, key_sha256),
    UNIQUE (tenant_id, store_id, id),
    CHECK (state <> 'AUTHORIZED' OR cash_register_id IS NOT NULL),
    CHECK ((state = 'REVOKED') = (revoke_reason IS NOT NULL))
);

CREATE UNIQUE INDEX pos_terminal_one_current ON commerce.pos_terminal(installation_id) WHERE state <> 'REVOKED';
CREATE INDEX pos_terminal_by_scope ON commerce.pos_terminal(tenant_id, store_id, id);
CREATE INDEX pos_terminal_authorized_by_register ON commerce.pos_terminal(tenant_id, store_id, cash_register_id)
    WHERE state = 'AUTHORIZED';

CREATE TABLE commerce.pos_enrollment_intent (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    installation_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES commerce.global_user(id),
    session_binding text NOT NULL,
    authority jsonb NOT NULL,
    public_key bytea NOT NULL CHECK (octet_length(public_key) = 65 AND get_byte(public_key, 0) = 4),
    name text COLLATE "C" NOT NULL CHECK (char_length(name) BETWEEN 1 AND 120),
    lifecycle_generation bigint NOT NULL CHECK (lifecycle_generation >= 0),
    credential_generation bigint NOT NULL CHECK (credential_generation >= 0),
    expires_at timestamptz NOT NULL,
    result_id uuid,
    result_lifecycle bigint,
    result_credential bigint,
    UNIQUE (tenant_id, store_id, id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store(tenant_id, id),
    FOREIGN KEY (tenant_id, store_id, result_id) REFERENCES commerce.pos_terminal(tenant_id, store_id, id),
    CHECK ((result_id IS NULL) = (result_lifecycle IS NULL) AND (result_id IS NULL) = (result_credential IS NULL))
);
CREATE INDEX pos_intent_expiry ON commerce.pos_enrollment_intent(tenant_id, store_id, expires_at);

CREATE TABLE commerce.pos_challenge (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    installation_id uuid NOT NULL,
    intent_id uuid,
    terminal_id uuid,
    actor_id uuid NOT NULL REFERENCES commerce.global_user(id),
    session_binding text NOT NULL,
    purpose text NOT NULL CHECK (purpose IN ('ENROLL', 'AUTHORIZE', 'ROTATE', 'CHECK')),
    context jsonb NOT NULL,
    public_key bytea NOT NULL CHECK (octet_length(public_key) = 65),
    candidate_key bytea CHECK (octet_length(candidate_key) = 65),
    issued_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    consumed_at timestamptz,
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store(tenant_id, id),
    FOREIGN KEY (tenant_id, store_id, intent_id) REFERENCES commerce.pos_enrollment_intent(tenant_id, store_id, id),
    FOREIGN KEY (tenant_id, store_id, terminal_id) REFERENCES commerce.pos_terminal(tenant_id, store_id, id),
    CHECK ((purpose = 'ENROLL' AND intent_id IS NOT NULL AND terminal_id IS NULL)
        OR (purpose <> 'ENROLL' AND terminal_id IS NOT NULL AND intent_id IS NULL)),
    CHECK ((purpose = 'ROTATE') = (candidate_key IS NOT NULL)),
    CHECK (expires_at > issued_at)
);
CREATE INDEX pos_challenge_rate ON commerce.pos_challenge(tenant_id, store_id, actor_id, issued_at);
CREATE INDEX pos_challenge_expiry ON commerce.pos_challenge(tenant_id, store_id, expires_at);

CREATE TABLE commerce.pos_audit_event (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    terminal_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES commerce.global_user(id),
    action text NOT NULL CHECK (action IN ('ENROLLED', 'LINKED', 'RELINKED', 'AUTHORIZED', 'REVOKED', 'ROTATED')),
    revision_after bigint NOT NULL CHECK (revision_after > 0),
    lifecycle_generation bigint NOT NULL,
    credential_generation bigint NOT NULL,
    occurred_at timestamptz NOT NULL,
    previous_state text,
    new_state text NOT NULL,
    previous_register_id uuid,
    new_register_id uuid,
    name text NOT NULL,
    reason text CHECK (reason IN ('LOST', 'COMPROMISED', 'CREDENTIAL_REPLACEMENT', 'RETIRED', 'OTHER', 'TRANSFER')),
    FOREIGN KEY (tenant_id, store_id, terminal_id) REFERENCES commerce.pos_terminal(tenant_id, store_id, id),
    UNIQUE (tenant_id, store_id, terminal_id, revision_after)
);
CREATE INDEX pos_audit_by_scope ON commerce.pos_audit_event(tenant_id, store_id, id);

GRANT USAGE ON SCHEMA commerce TO commerce_pos_reader, commerce_pos_writer, commerce_pos_registry,
    commerce_pos_session_guard, commerce_pos_cash_guard;

GRANT SELECT (primary_id, session_id, principal_name, expiry_time), UPDATE (expiry_time)
    ON commerce.spring_session TO commerce_pos_session_guard;
GRANT SELECT (id, access_epoch), UPDATE (updated_at) ON commerce.global_user TO commerce_pos_writer;
GRANT SELECT (id, access_epoch) ON commerce.global_user TO commerce_pos_reader;
GRANT SELECT (tenant_id, user_id, access_epoch) ON commerce.tenant_membership TO commerce_pos_writer, commerce_pos_reader;
GRANT SELECT (tenant_id, store_id, user_id, status, revision) ON commerce.store_operational_assignment
    TO commerce_pos_writer, commerce_pos_reader;
GRANT SELECT (tenant_id, store_id, id, state) ON commerce.store_cash_register TO commerce_pos_reader, commerce_pos_writer;
GRANT SELECT ON commerce.pos_terminal TO commerce_pos_reader, commerce_pos_writer;
GRANT SELECT (tenant_id, store_id, cash_register_id, state) ON commerce.pos_terminal TO commerce_pos_cash_guard;
GRANT INSERT (tenant_id, store_id, installation_id, name, key_sha256, credential_generation, lifecycle_generation)
    ON commerce.pos_terminal TO commerce_pos_writer;
GRANT UPDATE (cash_register_id, state, key_sha256, credential_generation, revision, revoke_reason, updated_at)
    ON commerce.pos_terminal TO commerce_pos_writer;
GRANT SELECT ON commerce.pos_audit_event TO commerce_pos_reader;
GRANT INSERT (tenant_id, store_id, terminal_id, actor_id, action, revision_after, lifecycle_generation,
    credential_generation, occurred_at, previous_state, new_state, previous_register_id,
    new_register_id, name, reason) ON commerce.pos_audit_event TO commerce_pos_writer;
GRANT SELECT, INSERT ON commerce.pos_installation, commerce.pos_installation_key TO commerce_pos_registry;
GRANT UPDATE (lifecycle_generation, credential_generation, tenant_id, store_id, key_sha256, revoke_reason)
    ON commerce.pos_installation TO commerce_pos_registry;
GRANT UPDATE (retired_at) ON commerce.pos_installation_key TO commerce_pos_registry;
GRANT SELECT, INSERT, DELETE ON commerce.pos_enrollment_intent, commerce.pos_challenge TO commerce_pos_registry;
GRANT UPDATE (result_id, result_lifecycle, result_credential) ON commerce.pos_enrollment_intent TO commerce_pos_registry;
GRANT UPDATE (consumed_at) ON commerce.pos_challenge TO commerce_pos_registry;

DO $$
DECLARE
    relation text;
BEGIN
    FOREACH relation IN ARRAY ARRAY['pos_terminal', 'pos_audit_event', 'pos_enrollment_intent', 'pos_challenge'] LOOP
        EXECUTE format('ALTER TABLE commerce.%I ENABLE ROW LEVEL SECURITY', relation);
        EXECUTE format('ALTER TABLE commerce.%I FORCE ROW LEVEL SECURITY', relation);
    END LOOP;
END;
$$;

CREATE POLICY pos_terminal_select ON commerce.pos_terminal FOR SELECT
    TO commerce_pos_reader, commerce_pos_writer, commerce_pos_cash_guard
    USING (commerce.cash_register_scope(tenant_id, store_id));
CREATE POLICY pos_terminal_insert ON commerce.pos_terminal FOR INSERT TO commerce_pos_writer
    WITH CHECK (commerce.cash_register_scope(tenant_id, store_id));
CREATE POLICY pos_terminal_update ON commerce.pos_terminal FOR UPDATE TO commerce_pos_writer
    USING (commerce.cash_register_scope(tenant_id, store_id))
    WITH CHECK (commerce.cash_register_scope(tenant_id, store_id));
CREATE POLICY pos_audit_select ON commerce.pos_audit_event FOR SELECT TO commerce_pos_reader
    USING (commerce.cash_register_scope(tenant_id, store_id));
CREATE POLICY pos_audit_insert ON commerce.pos_audit_event FOR INSERT TO commerce_pos_writer
    WITH CHECK (commerce.cash_register_scope(tenant_id, store_id) AND actor_id = commerce.context_uuid('commerce.actor_id'));
CREATE POLICY pos_intent_registry ON commerce.pos_enrollment_intent TO commerce_pos_registry
    USING (commerce.cash_register_scope(tenant_id, store_id))
    WITH CHECK (commerce.cash_register_scope(tenant_id, store_id) AND actor_id = commerce.context_uuid('commerce.actor_id'));
CREATE POLICY pos_challenge_registry ON commerce.pos_challenge TO commerce_pos_registry
    USING (commerce.cash_register_scope(tenant_id, store_id))
    WITH CHECK (commerce.cash_register_scope(tenant_id, store_id) AND actor_id = commerce.context_uuid('commerce.actor_id'));
CREATE POLICY pos_read_membership ON commerce.tenant_membership FOR SELECT TO commerce_pos_writer, commerce_pos_reader
    USING (tenant_id = commerce.context_uuid('commerce.tenant_id') AND user_id = commerce.context_uuid('commerce.actor_id'));
CREATE POLICY pos_read_assignment ON commerce.store_operational_assignment
    FOR SELECT TO commerce_pos_writer, commerce_pos_reader
    USING (commerce.cash_register_scope(tenant_id, store_id) AND user_id = commerce.context_uuid('commerce.actor_id'));
CREATE POLICY pos_read_register ON commerce.store_cash_register FOR SELECT TO commerce_pos_writer, commerce_pos_reader
    USING (commerce.cash_register_scope(tenant_id, store_id));

CREATE FUNCTION commerce.pos_session_deadline(p_actor uuid, p_session text, p_absolute_ms bigint, p_lock boolean)
RETURNS timestamptz LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    row_session record;
    expires timestamptz;
BEGIN
    IF p_lock THEN
        SELECT s.primary_id, s.session_id, s.principal_name, s.expiry_time INTO row_session
        FROM commerce.spring_session s WHERE s.session_id = p_session FOR SHARE OF s;
    ELSE
        SELECT s.primary_id, s.session_id, s.principal_name, s.expiry_time INTO row_session
        FROM commerce.spring_session s WHERE s.session_id = p_session;
    END IF;
    IF NOT FOUND OR p_absolute_ms IS NULL OR row_session.principal_name IS DISTINCT FROM p_actor::text
        OR trim(row_session.session_id) IS DISTINCT FROM p_session
    THEN
        RAISE EXCEPTION 'Session required' USING ERRCODE = 'P2081';
    END IF;
    expires := to_timestamp(least(row_session.expiry_time, p_absolute_ms) / 1000.0);
    IF expires <= clock_timestamp() THEN
        RAISE EXCEPTION 'Session required' USING ERRCODE = 'P2081';
    END IF;
    RETURN expires;
END;
$$;

CREATE FUNCTION commerce.pos_b64(p_bytes bytea) RETURNS text
LANGUAGE sql IMMUTABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$ SELECT rtrim(translate(replace(encode(p_bytes, 'base64'), E'\n', ''), '+/', '-_'), '=') $$;

CREATE FUNCTION commerce.pos_decode(p_value text, p_size integer) RETURNS bytea
LANGUAGE plpgsql IMMUTABLE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE decoded bytea;
BEGIN
    IF p_value IS NULL OR p_value COLLATE "C" !~ '^[A-Za-z0-9_-]+$'
        OR length(p_value) <> (p_size * 8 + 5) / 6 THEN
        RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END IF;
    decoded := decode(translate(p_value, '-_', '+/') || repeat('=', (4 - length(p_value) % 4) % 4), 'base64');
    IF octet_length(decoded) <> p_size OR commerce.pos_b64(decoded) <> p_value
        OR (p_size = 65 AND get_byte(decoded, 0) <> 4)
    THEN
        RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END IF;
    RETURN decoded;
END;
$$;

CREATE FUNCTION commerce.pos_time(p_value timestamptz) RETURNS text
LANGUAGE sql STABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$ SELECT to_char(p_value AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') $$;

CREATE FUNCTION commerce.pos_terminal_body(p_row commerce.pos_terminal) RETURNS jsonb
LANGUAGE sql STABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$
    SELECT jsonb_build_object('id', p_row.id, 'installationId', p_row.installation_id,
        'name', p_row.name, 'state', p_row.state, 'cashRegisterId', p_row.cash_register_id,
        'keySha256', encode(p_row.key_sha256, 'hex'), 'credentialGeneration', p_row.credential_generation::text,
        'onlineConfigured', p_row.state = 'AUTHORIZED',
        'createdAt', commerce.pos_time(p_row.created_at), 'updatedAt', commerce.pos_time(p_row.updated_at))
$$;

CREATE FUNCTION commerce.pos_installation_get(p_installation uuid) RETURNS jsonb
LANGUAGE sql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    SELECT to_jsonb(i) || jsonb_build_object('publicKey', commerce.pos_b64(k.public_key))
    FROM commerce.pos_installation i JOIN commerce.pos_installation_key k
      ON k.installation_id = i.id AND k.generation = i.credential_generation AND k.key_sha256 = i.key_sha256
    WHERE i.id = p_installation
$$;

CREATE FUNCTION commerce.pos_installation_change(p_action text, p_installation uuid, p_key bytea, p_reason text)
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    scoped_tenant uuid := commerce.context_uuid('commerce.tenant_id');
    scoped_store uuid := commerce.context_uuid('commerce.store_id');
    key_hash bytea := sha256(p_key);
    next_generation bigint := 1;
    old_hash bytea;
BEGIN
    IF p_action = 'CREATE' THEN
        INSERT INTO commerce.pos_installation(id, lifecycle_generation, credential_generation, tenant_id, store_id, key_sha256)
        VALUES (p_installation, 1, 1, scoped_tenant, scoped_store, key_hash);
    ELSIF p_action = 'ROTATE' THEN
        SELECT i.credential_generation + 1, i.key_sha256 INTO STRICT next_generation, old_hash
        FROM commerce.pos_installation i WHERE id = p_installation
            AND tenant_id = scoped_tenant AND store_id = scoped_store AND revoke_reason IS NULL;
    ELSIF p_action = 'REVOKE' THEN
        UPDATE commerce.pos_installation SET lifecycle_generation = lifecycle_generation + 1, revoke_reason = p_reason
        WHERE id = p_installation AND tenant_id = scoped_tenant AND store_id = scoped_store AND revoke_reason IS NULL;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
        END IF;
        RETURN;
    ELSIF p_action = 'REENROLL' THEN
        UPDATE commerce.pos_installation SET tenant_id = scoped_tenant, store_id = scoped_store, revoke_reason = NULL
        WHERE id = p_installation AND NOT closed AND key_sha256 = key_hash
            AND ((revoke_reason IN ('RETIRED','OTHER') AND tenant_id = scoped_tenant AND store_id = scoped_store)
                OR (revoke_reason = 'TRANSFER' AND (tenant_id, store_id) <> (scoped_tenant, scoped_store)));
        IF NOT FOUND THEN
            RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
        END IF;
        RETURN;
    ELSE
        RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END IF;

    INSERT INTO commerce.pos_installation_key(key_sha256, installation_id, generation, public_key)
    VALUES (key_hash, p_installation, next_generation, p_key)
    ON CONFLICT (key_sha256) DO NOTHING;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
    END IF;
    IF p_action = 'ROTATE' THEN
        UPDATE commerce.pos_installation_key SET retired_at = clock_timestamp() WHERE key_sha256 = old_hash;
        UPDATE commerce.pos_installation SET credential_generation = next_generation, key_sha256 = key_hash
        WHERE id = p_installation;
    END IF;
END;
$$;

CREATE FUNCTION commerce.pos_intent_get(p_id uuid, p_lock boolean) RETURNS commerce.pos_enrollment_intent
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE result commerce.pos_enrollment_intent;
BEGIN
    IF p_lock THEN
        SELECT i.* INTO result FROM commerce.pos_enrollment_intent i WHERE i.id = p_id FOR UPDATE OF i;
    ELSE
        SELECT i.* INTO result FROM commerce.pos_enrollment_intent i WHERE i.id = p_id;
    END IF;
    RETURN result;
END;
$$;

CREATE FUNCTION commerce.pos_intent_create(p_installation uuid, p_binding text, p_authority jsonb,
    p_key bytea, p_name text, p_lifecycle bigint, p_credential bigint, p_expires timestamptz) RETURNS commerce.pos_enrollment_intent
LANGUAGE sql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    INSERT INTO commerce.pos_enrollment_intent(tenant_id, store_id, installation_id, actor_id, session_binding,
        authority, public_key, name, lifecycle_generation, credential_generation, expires_at)
    VALUES (commerce.context_uuid('commerce.tenant_id'), commerce.context_uuid('commerce.store_id'),
        p_installation, commerce.context_uuid('commerce.actor_id'), p_binding, p_authority, p_key,
        p_name, p_lifecycle, p_credential, p_expires)
    RETURNING *
$$;

CREATE FUNCTION commerce.pos_intent_resolve(p_id uuid, p_terminal uuid, p_lifecycle bigint, p_credential bigint)
RETURNS void LANGUAGE sql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    UPDATE commerce.pos_enrollment_intent SET result_id = p_terminal, result_lifecycle = p_lifecycle,
        result_credential = p_credential WHERE id = p_id AND actor_id = commerce.context_uuid('commerce.actor_id')
$$;

CREATE FUNCTION commerce.pos_challenge_get(p_id uuid, p_lock boolean) RETURNS commerce.pos_challenge
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE result commerce.pos_challenge;
BEGIN
    IF p_lock THEN
        SELECT c.* INTO result FROM commerce.pos_challenge c WHERE c.id = p_id FOR UPDATE OF c;
    ELSE
        SELECT c.* INTO result FROM commerce.pos_challenge c WHERE c.id = p_id;
    END IF;
    RETURN result;
END;
$$;

CREATE FUNCTION commerce.pos_challenge_create(p_context jsonb, p_public bytea, p_candidate bytea)
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE scoped_actor uuid := commerce.context_uuid('commerce.actor_id');
BEGIN
    IF (SELECT count(*) FROM commerce.pos_challenge WHERE actor_id = scoped_actor
        AND issued_at > clock_timestamp() - interval '1 minute') >= 60
    THEN
        RAISE EXCEPTION 'POS challenge rate exceeded' USING ERRCODE = 'P2089';
    END IF;
    INSERT INTO commerce.pos_challenge(id, tenant_id, store_id, installation_id, intent_id, terminal_id,
        actor_id, session_binding, purpose, context, public_key, candidate_key, issued_at, expires_at)
    VALUES ((p_context->>'challengeId')::uuid, (p_context->>'tenantId')::uuid, (p_context->>'storeId')::uuid,
        (p_context->>'installationId')::uuid, (p_context->>'intentId')::uuid, (p_context->>'terminalId')::uuid,
        scoped_actor, p_context->>'sessionBinding', p_context->>'purpose', p_context, p_public, p_candidate,
        (p_context->>'issuedAt')::timestamptz, (p_context->>'expiresAt')::timestamptz);
END;
$$;

CREATE FUNCTION commerce.pos_challenge_consume(p_id uuid) RETURNS void
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    UPDATE commerce.pos_challenge SET consumed_at = clock_timestamp()
    WHERE id = p_id AND actor_id = commerce.context_uuid('commerce.actor_id')
        AND consumed_at IS NULL AND expires_at > clock_timestamp();
    IF NOT FOUND THEN
        RAISE EXCEPTION 'POS proof unavailable' USING ERRCODE = 'P2086';
    END IF;
END;
$$;

CREATE FUNCTION commerce.pos_prune_expired() RETURNS void
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    -- Opportunistic and bounded. Skip rows held by another in-flight decision.
    DELETE FROM commerce.pos_challenge c WHERE c.id IN (
        SELECT stale.id FROM commerce.pos_challenge stale
        WHERE stale.expires_at < clock_timestamp() - interval '1 day'
        LIMIT 50 FOR UPDATE OF stale SKIP LOCKED);
    DELETE FROM commerce.pos_enrollment_intent i WHERE i.id IN (
        SELECT stale.id FROM commerce.pos_enrollment_intent stale
        WHERE stale.expires_at < clock_timestamp() - interval '1 day'
            AND NOT EXISTS (SELECT 1 FROM commerce.pos_challenge c WHERE c.intent_id = stale.id)
        LIMIT 50 FOR UPDATE OF stale SKIP LOCKED);
END;
$$;

CREATE FUNCTION commerce.pos_role(p_tenant uuid, p_store uuid, p_mode text) RETURNS text
LANGUAGE plpgsql STABLE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE role_name text;
BEGIN
    BEGIN
        role_name := commerce.get_operational_access(p_tenant, p_store);
    EXCEPTION WHEN SQLSTATE 'P2001' THEN
        RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
    END;
    IF (p_mode = 'ADMIN' AND role_name <> 'ADMIN')
        OR (p_mode = 'MANAGE' AND role_name NOT IN ('ADMIN', 'RESPONSABLE_SUCURSAL'))
    THEN
        RAISE EXCEPTION 'POS access denied' USING ERRCODE = 'P2083';
    END IF;
    RETURN role_name;
END;
$$;

CREATE FUNCTION commerce.pos_authority(p_role text, p_actor uuid, p_tenant uuid, p_store uuid) RETURNS jsonb
LANGUAGE sql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT jsonb_build_object('globalEpoch', u.access_epoch::text, 'membershipEpoch', m.access_epoch::text,
        'assignmentRevision', (CASE WHEN p_role = 'ADMIN' THEN 0 ELSE a.revision END)::text,
        'effectiveRole', p_role)
    FROM commerce.global_user u
    JOIN commerce.tenant_membership m ON m.user_id = u.id AND m.tenant_id = p_tenant
    LEFT JOIN commerce.store_operational_assignment a ON a.user_id = u.id AND a.tenant_id = p_tenant
        AND a.store_id = p_store AND a.status = 'ACTIVE'
    WHERE u.id = p_actor
$$;

CREATE FUNCTION commerce.pos_active_register(p_register uuid) RETURNS boolean
LANGUAGE sql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT EXISTS (SELECT 1 FROM commerce.store_cash_register r
        WHERE r.id = p_register AND commerce.cash_register_scope(r.tenant_id, r.store_id) AND r.state = 'ACTIVE')
$$;

CREATE FUNCTION commerce.pos_snapshot(p_terminal commerce.pos_terminal, p_authority jsonb) RETURNS jsonb
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT jsonb_build_object('terminal', commerce.pos_terminal_body(p_terminal), 'authorization', p_authority,
        'lifecycleGeneration', p_terminal.lifecycle_generation::text, 'terminalRevision', p_terminal.revision::text)
$$;

CREATE FUNCTION commerce.pos_reader_page(p_tenant uuid, p_store uuid, p_mode text,
    p_terminal uuid, p_after uuid, p_limit integer) RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    role_name text := commerce.pos_role(p_tenant, p_store, CASE p_mode WHEN 'AUDIT' THEN 'ADMIN'
        WHEN 'HISTORY' THEN 'MANAGE' ELSE 'READ' END);
    result jsonb;
BEGIN
    IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100 THEN
        RAISE EXCEPTION 'Invalid POS page' USING ERRCODE = 'P2080';
    END IF;
    IF p_mode = 'HISTORY' AND NOT EXISTS (SELECT 1 FROM commerce.pos_terminal t WHERE t.id = p_terminal
        AND t.tenant_id = p_tenant AND t.store_id = p_store) THEN
        RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
    END IF;
    IF p_mode = 'LIST' THEN
        WITH filtered AS (
            SELECT t.id,
                CASE WHEN role_name = 'OPERADOR_CAJA'
                    THEN jsonb_build_object('id', t.id, 'name', t.name, 'cashRegisterId', t.cash_register_id)
                    ELSE commerce.pos_terminal_body(t) END AS body
            FROM commerce.pos_terminal t WHERE t.tenant_id = p_tenant AND t.store_id = p_store
                AND (p_after IS NULL OR t.id > p_after)
                AND (role_name <> 'OPERADOR_CAJA'
                    OR (t.state = 'AUTHORIZED' AND commerce.pos_active_register(t.cash_register_id)))
            ORDER BY t.id LIMIT p_limit + 1
        ), page AS (SELECT * FROM filtered ORDER BY id LIMIT p_limit)
        SELECT jsonb_build_object('items', coalesce(jsonb_agg(body ORDER BY id), '[]'),
            'nextCursor', CASE WHEN (SELECT count(*) FROM filtered) > p_limit
                THEN (SELECT id FROM page ORDER BY id DESC LIMIT 1) END)
        INTO result FROM page;
    ELSE
        WITH filtered AS (
            SELECT a.id,
                CASE WHEN p_mode = 'HISTORY' THEN jsonb_build_object('occurredAt', commerce.pos_time(a.occurred_at),
                    'state', a.new_state)
                ELSE jsonb_build_object('id', a.id, 'tenantId', a.tenant_id, 'storeId', a.store_id,
                    'terminalId', a.terminal_id, 'occurredAt', commerce.pos_time(a.occurred_at),
                    'actorUserId', a.actor_id, 'action', a.action, 'result', 'APPLIED', 'previousState', a.previous_state,
                    'newState', a.new_state, 'previousCashRegisterId', a.previous_register_id,
                    'newCashRegisterId', a.new_register_id, 'name', a.name, 'reason', a.reason) END AS body
            FROM commerce.pos_audit_event a
            WHERE a.tenant_id = p_tenant AND a.store_id = p_store
                AND (p_mode = 'AUDIT' OR a.terminal_id = p_terminal
                    AND a.previous_state IS DISTINCT FROM a.new_state)
                AND (p_after IS NULL OR a.id > p_after)
            ORDER BY a.id LIMIT p_limit + 1
        ), page AS (SELECT * FROM filtered ORDER BY id LIMIT p_limit)
        SELECT jsonb_build_object('items', coalesce(jsonb_agg(body ORDER BY id), '[]'),
            'nextCursor', CASE WHEN (SELECT count(*) FROM filtered) > p_limit
                THEN (SELECT id FROM page ORDER BY id DESC LIMIT 1) END)
        INTO result FROM page;
    END IF;
    RETURN result;
END;
$$;

CREATE FUNCTION commerce.pos_audit_record(p_actor uuid, p_previous commerce.pos_terminal,
    p_current commerce.pos_terminal, p_action text) RETURNS void
LANGUAGE sql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
    INSERT INTO commerce.pos_audit_event(tenant_id, store_id, terminal_id, actor_id, action, revision_after,
        lifecycle_generation, credential_generation, occurred_at, previous_state, new_state,
        previous_register_id, new_register_id, name, reason)
    VALUES (p_current.tenant_id, p_current.store_id, p_current.id, p_actor, p_action, p_current.revision,
        p_current.lifecycle_generation, p_current.credential_generation, p_current.updated_at, p_previous.state,
        p_current.state, p_previous.cash_register_id, p_current.cash_register_id, p_current.name, p_current.revoke_reason)
$$;

CREATE FUNCTION commerce.pos_enroll(p_actor uuid, p_tenant uuid, p_store uuid, p_role text,
    p_intent commerce.pos_enrollment_intent, p_ledger jsonb) RETURNS jsonb
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    current_row commerce.pos_terminal;
    life bigint := coalesce((p_ledger->>'lifecycle_generation')::bigint, 1);
    credential bigint := coalesce((p_ledger->>'credential_generation')::bigint, 1);
    key_hash bytea := sha256(p_intent.public_key);
BEGIN
    SELECT t.* INTO current_row FROM commerce.pos_terminal t
        WHERE t.tenant_id = p_tenant AND t.store_id = p_store
            AND t.installation_id = p_intent.installation_id AND t.state <> 'REVOKED';

    IF p_intent.result_id IS NOT NULL OR current_row.id IS NOT NULL THEN
        IF current_row.id IS NOT NULL AND current_row.name = p_intent.name AND current_row.key_sha256 = key_hash
            AND NOT (p_ledger->>'closed')::boolean
            AND ((p_intent.result_id = current_row.id AND (p_intent.result_lifecycle, p_intent.result_credential) = (life, credential))
                OR (p_intent.result_id IS NULL AND ((p_intent.lifecycle_generation, p_intent.credential_generation) = (life, credential)
                    OR ((p_intent.lifecycle_generation, p_intent.credential_generation) = (0, 0) AND (life, credential) = (1, 1)))))
        THEN
            PERFORM commerce.pos_intent_resolve(p_intent.id, current_row.id, life, credential);
            RETURN jsonb_build_object('status', 200, 'id', current_row.id);
        END IF;
        RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
    END IF;

    IF p_ledger IS NULL AND (p_intent.lifecycle_generation, p_intent.credential_generation) = (0, 0) THEN
        PERFORM commerce.pos_installation_change('CREATE', p_intent.installation_id, p_intent.public_key, NULL);
    ELSIF p_ledger IS NOT NULL AND p_ledger->>'publicKey' = commerce.pos_b64(p_intent.public_key)
        AND (p_intent.lifecycle_generation, p_intent.credential_generation) = (life, credential)
        AND (p_ledger->>'revoke_reason' <> 'TRANSFER' OR p_role = 'ADMIN')
    THEN
        PERFORM commerce.pos_installation_change('REENROLL', p_intent.installation_id, p_intent.public_key, NULL);
    ELSE
        RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
    END IF;
    INSERT INTO commerce.pos_terminal(tenant_id, store_id, installation_id, name, key_sha256,
        credential_generation, lifecycle_generation)
    VALUES (p_tenant, p_store, p_intent.installation_id, p_intent.name, key_hash, credential, life)
    RETURNING * INTO current_row;
    PERFORM commerce.pos_intent_resolve(p_intent.id, current_row.id, life, credential);
    PERFORM commerce.pos_audit_record(p_actor, NULL, current_row, 'ENROLLED');
    RETURN jsonb_build_object('status', 201, 'id', current_row.id, 'terminal', commerce.pos_terminal_body(current_row));
END;
$$;

CREATE FUNCTION commerce.pos_change_terminal(p_actor uuid, p_action text, p_existing commerce.pos_terminal,
    p_register uuid, p_reason text, p_candidate bytea) RETURNS void
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    changed_row commerce.pos_terminal;
    next_state text := p_existing.state;
    next_hash bytea := p_existing.key_sha256;
    next_generation bigint := p_existing.credential_generation;
    next_reason text := p_existing.revoke_reason;
    next_register uuid := p_existing.cash_register_id;
    event_action text;
BEGIN
    IF p_action = 'REVOKE' AND p_existing.state = 'REVOKED' AND p_reason = p_existing.revoke_reason THEN
        RETURN;
    END IF;
    IF p_existing.state = 'REVOKED' THEN
        RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
    END IF;
    CASE p_action
        WHEN 'LINK' THEN
            IF p_existing.state <> 'PENDING' OR NOT commerce.pos_active_register(p_register) THEN
                RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
            END IF;
            IF p_register = next_register THEN RETURN; END IF;
            event_action := CASE WHEN next_register IS NULL THEN 'LINKED' ELSE 'RELINKED' END;
            next_register := p_register;
        WHEN 'AUTHORIZE' THEN
            IF NOT commerce.pos_active_register(p_register) THEN
                RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
            END IF;
            IF next_state = 'AUTHORIZED' AND next_register = p_register THEN RETURN; END IF;
            event_action := CASE WHEN next_state = 'AUTHORIZED' THEN 'RELINKED' ELSE 'AUTHORIZED' END;
            next_register := p_register;
            next_state := 'AUTHORIZED';
        WHEN 'REVOKE' THEN
            IF p_reason IS NULL OR p_reason NOT IN ('LOST', 'RETIRED', 'COMPROMISED', 'TRANSFER',
                'CREDENTIAL_REPLACEMENT', 'OTHER') THEN
                RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
            END IF;
            PERFORM commerce.pos_installation_change('REVOKE', p_existing.installation_id, NULL, p_reason);
            next_state := 'REVOKED';
            next_reason := p_reason;
            event_action := 'REVOKED';
        WHEN 'ROTATE' THEN
            PERFORM commerce.pos_installation_change('ROTATE', p_existing.installation_id, p_candidate, NULL);
            next_hash := sha256(p_candidate);
            next_generation := next_generation + 1;
            event_action := 'ROTATED';
        ELSE
            RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END CASE;
    UPDATE commerce.pos_terminal SET state = next_state, cash_register_id = next_register,
        key_sha256 = next_hash, credential_generation = next_generation, revoke_reason = next_reason,
        revision = revision + 1, updated_at = clock_timestamp()
    WHERE id = p_existing.id RETURNING * INTO STRICT changed_row;
    PERFORM commerce.pos_audit_record(p_actor, p_existing, changed_row, event_action);
END;
$$;

CREATE FUNCTION commerce.pos_command(p_actor uuid, p_tenant uuid, p_store uuid, p_session text, p_absolute_ms bigint,
    p_session_binding text, p_operation text, p_input jsonb) RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    row_terminal commerce.pos_terminal;
    row_intent commerce.pos_enrollment_intent;
    row_challenge commerce.pos_challenge;
    terminal_id uuid := (p_input->>'terminalId')::uuid;
    intent_id uuid := (p_input->>'intentId')::uuid;
    challenge_id uuid := (p_input->>'challengeId')::uuid;
    register_id uuid := (p_input->>'cashRegisterId')::uuid;
    installation_id uuid;
    ledger jsonb;
    authority jsonb;
    role_name text;
    mode text;
    action text := CASE WHEN p_operation = 'ISSUE' THEN p_input->>'purpose' ELSE p_input->>'action' END;
    expires_session timestamptz;
    issued timestamptz;
    expires timestamptz;
    proof_context jsonb;
    public_key bytea;
    candidate_key bytea;
    lifetime bigint;
    credential bigint;
    result jsonb;
    expected_proof_error text := CASE WHEN action = 'CHECK' THEN 'P2084' ELSE 'P2086' END;
BEGIN
    PERFORM set_config('commerce.actor_id', coalesce(p_actor::text, ''), true);
    PERFORM set_config('commerce.tenant_id', coalesce(p_tenant::text, ''), true);
    PERFORM set_config('commerce.store_id', coalesce(p_store::text, ''), true);
    mode := CASE
        WHEN p_operation = 'ACCESS' THEN p_input->>'mode'
        WHEN p_operation = 'AUDIT' THEN 'ADMIN'
        WHEN p_operation = 'LIST' THEN 'READ'
        WHEN action = 'CHECK' THEN 'CHECK'
        ELSE 'MANAGE' END;
    PERFORM commerce.pos_session_deadline(p_actor, p_session, p_absolute_ms, false);
    role_name := commerce.pos_role(p_tenant, p_store, mode);

    IF terminal_id IS NOT NULL THEN
        SELECT t.* INTO row_terminal FROM commerce.pos_terminal t
        WHERE t.id = terminal_id AND t.tenant_id = p_tenant AND t.store_id = p_store;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
        END IF;
        installation_id := row_terminal.installation_id;
    END IF;
    IF p_operation = 'ACCESS' THEN
        IF mode = 'CHECK' AND terminal_id IS NOT NULL AND
            (row_terminal.state <> 'AUTHORIZED' OR NOT commerce.pos_active_register(row_terminal.cash_register_id))
        THEN
            RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
        END IF;
        RETURN jsonb_build_object('effectiveRole', role_name);
    END IF;
    IF p_operation IN ('LIST', 'HISTORY', 'AUDIT') THEN
        RETURN commerce.pos_reader_page(p_tenant, p_store, p_operation, terminal_id, (p_input->>'after')::uuid,
            coalesce((p_input->>'limit')::integer, 50));
    END IF;

    IF action = 'ENROLL' THEN
        IF intent_id IS NOT NULL THEN
            row_intent := commerce.pos_intent_get(intent_id, false);
            IF row_intent.id IS NULL OR row_intent.actor_id IS DISTINCT FROM p_actor
                OR row_intent.session_binding IS DISTINCT FROM p_session_binding
            THEN
                RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
            END IF;
            installation_id := row_intent.installation_id;
        ELSIF p_operation = 'ISSUE' THEN
            installation_id := (p_input->>'installationId')::uuid;
        END IF;
    END IF;
    IF installation_id IS NULL OR p_session_binding IS NULL THEN
        RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END IF;

    PERFORM pg_advisory_xact_lock(1347375873, hashtext(installation_id::text));
    PERFORM pg_advisory_xact_lock(hashtextextended(p_tenant::text, 485631));
    PERFORM u.id FROM commerce.global_user u WHERE u.id = p_actor FOR SHARE OF u;
    role_name := commerce.pos_role(p_tenant, p_store, mode);
    expires_session := commerce.pos_session_deadline(p_actor, p_session, p_absolute_ms, true);
    authority := commerce.pos_authority(role_name, p_actor, p_tenant, p_store);

    IF terminal_id IS NOT NULL THEN
        SELECT t.* INTO row_terminal FROM commerce.pos_terminal t
        WHERE t.id = terminal_id AND t.tenant_id = p_tenant AND t.store_id = p_store;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
        END IF;
    END IF;
    IF action = 'CHECK' AND (row_terminal.state IS DISTINCT FROM 'AUTHORIZED'
        OR NOT commerce.pos_active_register(row_terminal.cash_register_id)) THEN
        RAISE EXCEPTION 'POS resource unavailable' USING ERRCODE = 'P2084';
    END IF;
    IF p_operation = 'DETAIL' OR (p_operation = 'PREPARE' AND action IN ('DETAIL','LINK','REVOKE')) THEN
        RETURN commerce.pos_snapshot(row_terminal, authority);
    END IF;

    ledger := commerce.pos_installation_get(installation_id);
    lifetime := coalesce((ledger->>'lifecycle_generation')::bigint, 0);
    credential := coalesce((ledger->>'credential_generation')::bigint, 0);
    IF intent_id IS NOT NULL THEN
        row_intent := commerce.pos_intent_get(intent_id, true);
        IF row_intent.id IS NULL OR row_intent.actor_id IS DISTINCT FROM p_actor
           OR row_intent.session_binding IS DISTINCT FROM p_session_binding
           OR row_intent.authority IS DISTINCT FROM authority OR row_intent.expires_at <= clock_timestamp()
           OR NOT (
                (row_intent.result_id IS NOT NULL AND (row_intent.result_lifecycle, row_intent.result_credential) = (lifetime, credential))
                OR (row_intent.result_id IS NULL AND (
                    (row_intent.lifecycle_generation, row_intent.credential_generation) = (lifetime, credential)
                    OR ((row_intent.lifecycle_generation, row_intent.credential_generation) = (0, 0)
                        AND (lifetime, credential) = (1, 1)))))
        THEN
            RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
        END IF;
    END IF;

    IF p_operation = 'ISSUE' THEN
        IF action IS NULL OR action NOT IN ('ENROLL','AUTHORIZE','ROTATE','CHECK') THEN
            RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
        END IF;
        PERFORM commerce.pos_decode(p_input->>'nonce', 32);
        PERFORM commerce.pos_prune_expired();
        issued := date_trunc('milliseconds', clock_timestamp());
        IF action = 'ENROLL' THEN
            IF row_intent.id IS NULL THEN
                public_key := commerce.pos_decode(p_input->>'publicKey', 65);
                row_intent := commerce.pos_intent_create(installation_id, p_session_binding, authority, public_key,
                    p_input->>'name', lifetime, credential, least(expires_session, issued + interval '10 minutes'));
            ELSE
                public_key := row_intent.public_key;
            END IF;
        ELSE
            IF row_terminal.state = 'REVOKED' OR (action = 'AUTHORIZE' AND NOT commerce.pos_active_register(register_id)) THEN
                RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
            END IF;
            public_key := commerce.pos_decode(ledger->>'publicKey', 65);
            IF action = 'ROTATE' THEN
                candidate_key := commerce.pos_decode(p_input->>'candidatePublicKey', 65);
            END IF;
        END IF;
        expires := date_trunc('milliseconds', least(expires_session, row_intent.expires_at, issued + interval '2 minutes'));
        IF expires <= clock_timestamp() THEN
            RAISE EXCEPTION 'POS proof unavailable' USING ERRCODE = expected_proof_error;
        END IF;
        proof_context := authority || jsonb_build_object('domain', 'commerce.pos.proof.v1',
            'challengeId', gen_random_uuid(), 'nonce', p_input->>'nonce', 'purpose', action,
            'tenantId', p_tenant, 'storeId', p_store, 'installationId', installation_id, 'terminalId', terminal_id,
            'intentId', row_intent.id, 'actorId', p_actor, 'sessionBinding', p_session_binding,
            'lifecycleGeneration', lifetime::text, 'credentialGeneration', credential::text,
            'terminalRevision', row_terminal.revision::text, 'currentKeySha256', encode(sha256(public_key), 'hex'),
            'candidateKeySha256', encode(sha256(candidate_key), 'hex'),
            'registerId', CASE WHEN action = 'CHECK' THEN row_terminal.cash_register_id ELSE register_id END,
            'issuedAt', commerce.pos_time(issued), 'expiresAt', commerce.pos_time(expires));
        PERFORM commerce.pos_challenge_create(proof_context, public_key, candidate_key);
        PERFORM commerce.pos_session_deadline(p_actor, p_session, p_absolute_ms, true);
        RETURN commerce.pos_snapshot(row_terminal, authority) || jsonb_build_object('context', proof_context);
    END IF;

    IF p_operation NOT IN ('PREPARE','APPLY') OR action IS NULL OR action NOT IN (
        'ENROLL','AUTHORIZE','ROTATE','CHECK','LINK','REVOKE') THEN
        RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
    END IF;

    IF action IN ('ENROLL','AUTHORIZE','ROTATE','CHECK') THEN
        row_challenge := commerce.pos_challenge_get(challenge_id, true);
        proof_context := row_challenge.context;
        IF row_challenge.id IS NULL OR row_challenge.actor_id IS DISTINCT FROM p_actor
            OR row_challenge.session_binding IS DISTINCT FROM p_session_binding
            OR row_challenge.installation_id IS DISTINCT FROM installation_id
            OR row_challenge.purpose IS DISTINCT FROM action
            OR row_challenge.intent_id IS DISTINCT FROM intent_id
            OR row_challenge.terminal_id IS DISTINCT FROM terminal_id
            OR row_challenge.consumed_at IS NOT NULL OR row_challenge.expires_at <= clock_timestamp()
            OR NOT proof_context @> authority
            OR (action = 'AUTHORIZE' AND (proof_context->>'registerId')::uuid IS DISTINCT FROM register_id)
            OR (action = 'CHECK' AND (proof_context->>'registerId')::uuid IS DISTINCT FROM row_terminal.cash_register_id)
            OR (action <> 'ENROLL' AND (row_terminal.state = 'REVOKED'
                OR proof_context->>'terminalRevision' IS DISTINCT FROM row_terminal.revision::text
                OR proof_context->>'lifecycleGeneration' IS DISTINCT FROM lifetime::text
                OR proof_context->>'credentialGeneration' IS DISTINCT FROM credential::text
                OR proof_context->>'currentKeySha256' IS DISTINCT FROM encode(row_terminal.key_sha256, 'hex')))
        THEN
            RAISE EXCEPTION 'POS proof unavailable' USING ERRCODE = expected_proof_error;
        END IF;
        IF p_operation = 'PREPARE' THEN
            RETURN commerce.pos_snapshot(row_terminal, authority) || jsonb_build_object('context', proof_context,
                'publicKey', commerce.pos_b64(row_challenge.public_key), 'candidatePublicKey', commerce.pos_b64(row_challenge.candidate_key));
        END IF;
    END IF;

    IF p_operation = 'PREPARE' THEN
        RETURN commerce.pos_snapshot(row_terminal, authority);
    END IF;
    IF action = 'ENROLL' THEN
        result := commerce.pos_enroll(p_actor, p_tenant, p_store, role_name, row_intent, ledger);
    ELSE
        IF action <> 'CHECK' THEN
            PERFORM commerce.pos_change_terminal(p_actor, action, row_terminal, register_id, p_input->>'reason',
                row_challenge.candidate_key);
        END IF;
        result := jsonb_build_object('status', 204);
    END IF;
    PERFORM commerce.pos_session_deadline(p_actor, p_session, p_absolute_ms, true);
    IF intent_id IS NOT NULL AND row_intent.expires_at <= clock_timestamp() THEN
        RAISE EXCEPTION 'POS installation unavailable' USING ERRCODE = 'P2085';
    END IF;
    IF challenge_id IS NOT NULL THEN
        BEGIN
            PERFORM commerce.pos_challenge_consume(challenge_id);
        EXCEPTION WHEN SQLSTATE 'P2086' THEN
            RAISE EXCEPTION 'POS proof unavailable' USING ERRCODE = expected_proof_error;
        END;
    END IF;
    RETURN result;
END;
$$;

CREATE FUNCTION commerce.pos_cash_register_has_authorized_terminal(p_tenant uuid, p_store uuid, p_register uuid)
RETURNS boolean LANGUAGE sql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    SELECT commerce.cash_register_scope(p_tenant, p_store) AND EXISTS (
        SELECT 1 FROM commerce.pos_terminal t WHERE t.tenant_id = p_tenant AND t.store_id = p_store
            AND t.cash_register_id = p_register AND t.state = 'AUTHORIZED')
$$;

REVOKE ALL ON FUNCTION commerce.pos_session_deadline(uuid, text, bigint, boolean),
    commerce.pos_b64(bytea), commerce.pos_decode(text, integer), commerce.pos_time(timestamptz),
    commerce.pos_terminal_body(commerce.pos_terminal), commerce.pos_installation_get(uuid),
    commerce.pos_installation_change(text, uuid, bytea, text), commerce.pos_intent_get(uuid, boolean),
    commerce.pos_intent_create(uuid, text, jsonb, bytea, text, bigint, bigint, timestamptz),
    commerce.pos_intent_resolve(uuid, uuid, bigint, bigint), commerce.pos_challenge_get(uuid, boolean),
    commerce.pos_challenge_create(jsonb, bytea, bytea), commerce.pos_challenge_consume(uuid),
    commerce.pos_prune_expired(), commerce.pos_role(uuid, uuid, text), commerce.pos_authority(text, uuid, uuid, uuid),
    commerce.pos_active_register(uuid), commerce.pos_snapshot(commerce.pos_terminal, jsonb),
    commerce.pos_reader_page(uuid, uuid, text, uuid, uuid, integer),
    commerce.pos_audit_record(uuid, commerce.pos_terminal, commerce.pos_terminal, text),
    commerce.pos_enroll(uuid, uuid, uuid, text, commerce.pos_enrollment_intent, jsonb),
    commerce.pos_change_terminal(uuid, text, commerce.pos_terminal, uuid, text, bytea),
    commerce.pos_command(uuid, uuid, uuid, text, bigint, text, text, jsonb),
    commerce.pos_cash_register_has_authorized_terminal(uuid, uuid, uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION commerce.context_uuid(text), commerce.cash_register_scope(uuid, uuid)
    TO commerce_pos_reader, commerce_pos_writer, commerce_pos_registry, commerce_pos_cash_guard;
SET LOCAL ROLE commerce_operational_reader;
GRANT EXECUTE ON FUNCTION commerce.get_operational_access(uuid, uuid) TO commerce_pos_reader, commerce_pos_writer;
RESET ROLE;
GRANT EXECUTE ON FUNCTION commerce.pos_time(timestamptz), commerce.pos_terminal_body(commerce.pos_terminal),
    commerce.pos_role(uuid, uuid, text), commerce.pos_active_register(uuid)
    TO commerce_pos_reader, commerce_pos_writer;
GRANT EXECUTE ON FUNCTION commerce.pos_b64(bytea) TO commerce_pos_writer, commerce_pos_registry;
GRANT EXECUTE ON FUNCTION commerce.pos_decode(text, integer), commerce.pos_authority(text, uuid, uuid, uuid),
    commerce.pos_snapshot(commerce.pos_terminal, jsonb), commerce.pos_session_deadline(uuid, text, bigint, boolean),
    commerce.pos_reader_page(uuid, uuid, text, uuid, uuid, integer),
    commerce.pos_audit_record(uuid, commerce.pos_terminal, commerce.pos_terminal, text),
    commerce.pos_enroll(uuid, uuid, uuid, text, commerce.pos_enrollment_intent, jsonb),
    commerce.pos_change_terminal(uuid, text, commerce.pos_terminal, uuid, text, bytea),
    commerce.pos_installation_get(uuid), commerce.pos_installation_change(text, uuid, bytea, text),
    commerce.pos_intent_get(uuid, boolean), commerce.pos_intent_create(uuid, text, jsonb, bytea, text, bigint, bigint, timestamptz),
    commerce.pos_intent_resolve(uuid, uuid, bigint, bigint), commerce.pos_challenge_get(uuid, boolean),
    commerce.pos_challenge_create(jsonb, bytea, bytea), commerce.pos_challenge_consume(uuid), commerce.pos_prune_expired()
    TO commerce_pos_writer;
GRANT EXECUTE ON FUNCTION commerce.pos_command(uuid, uuid, uuid, text, bigint, text, text, jsonb) TO commerce_app;
GRANT EXECUTE ON FUNCTION commerce.pos_cash_register_has_authorized_terminal(uuid, uuid, uuid)
    TO commerce_cash_register_writer;

GRANT CREATE ON SCHEMA commerce TO commerce_pos_reader, commerce_pos_writer, commerce_pos_registry,
    commerce_pos_session_guard, commerce_pos_cash_guard;
ALTER FUNCTION commerce.pos_session_deadline(uuid, text, bigint, boolean) OWNER TO commerce_pos_session_guard;
ALTER FUNCTION commerce.pos_installation_get(uuid) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_installation_change(text, uuid, bytea, text) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_intent_get(uuid, boolean) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_intent_create(uuid, text, jsonb, bytea, text, bigint, bigint, timestamptz)
    OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_intent_resolve(uuid, uuid, bigint, bigint) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_challenge_get(uuid, boolean) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_challenge_create(jsonb, bytea, bytea) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_challenge_consume(uuid) OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_prune_expired() OWNER TO commerce_pos_registry;
ALTER FUNCTION commerce.pos_reader_page(uuid, uuid, text, uuid, uuid, integer) OWNER TO commerce_pos_reader;
ALTER FUNCTION commerce.pos_command(uuid, uuid, uuid, text, bigint, text, text, jsonb) OWNER TO commerce_pos_writer;
ALTER FUNCTION commerce.pos_cash_register_has_authorized_terminal(uuid, uuid, uuid) OWNER TO commerce_pos_cash_guard;
REVOKE CREATE ON SCHEMA commerce FROM commerce_pos_reader, commerce_pos_writer, commerce_pos_registry,
    commerce_pos_session_guard, commerce_pos_cash_guard;

-- Preserve all V7 precondition checks, owner and ACL. Add the predicate only
-- after the idempotent cases, while holding the existing company mutex.
GRANT CREATE ON SCHEMA commerce TO commerce_cash_register_writer;
SET LOCAL ROLE commerce_cash_register_writer;
CREATE OR REPLACE FUNCTION commerce.change_cash_register(
    p_tenant uuid, p_store uuid, p_register uuid, p_action text, p_value text, p_if_match text, p_input_error text
) RETURNS void
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor_role text := commerce.lock_cash_register_write(p_tenant, p_store);
    existing record;
    expected_tag text;
    next_name text;
    next_state text;
    next_reason text;
    event_action text;
    event_time timestamptz;
BEGIN
    SELECT r.code, r.name, r.state, r.retire_reason, r.revision, r.created_at, r.updated_at INTO existing
    FROM commerce.store_cash_register r
    WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND r.id = p_register;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Cash register unavailable' USING ERRCODE = 'P2001';
    END IF;
    PERFORM commerce.check_cash_register_input(p_input_error);

    IF p_action = 'RENAME' AND p_value IS NOT NULL AND char_length(p_value) <= 256
        AND commerce.cash_register_valid_name(btrim(p_value, ' ')) THEN
        next_name := btrim(p_value, ' ');
        next_state := 'ACTIVE';
        event_action := 'RENAMED';
    ELSIF p_action = 'RETIRE' AND p_value IN ('REPLACEMENT', 'STORE_REORGANIZATION', 'OTHER') THEN
        next_name := existing.name;
        next_state := 'RETIRED';
        next_reason := p_value;
        event_action := 'RETIRED';
    ELSE
        RAISE EXCEPTION 'Invalid cash register input' USING ERRCODE = 'P2021';
    END IF;
    IF p_if_match IS NULL THEN
        RAISE EXCEPTION 'Cash register precondition required' USING ERRCODE = 'P2025';
    END IF;
    IF char_length(p_if_match) > 256 OR p_if_match COLLATE "C" !~ '^"[!#-~]*"$' THEN
        RAISE EXCEPTION 'Invalid cash register precondition' USING ERRCODE = 'P2021';
    END IF;

    expected_tag := commerce.cash_register_etag(p_tenant, p_store, p_register, actor_role,
        existing.revision, existing.code, existing.name, existing.state, existing.created_at, existing.updated_at);
    IF p_if_match COLLATE "C" IS DISTINCT FROM expected_tag THEN
        RAISE EXCEPTION 'Cash register precondition stale' USING ERRCODE = 'P2023';
    END IF;

    IF existing.state = 'RETIRED' THEN
        IF p_action = 'RENAME' THEN
            RAISE EXCEPTION 'Cash register retired' USING ERRCODE = 'P2026';
        ELSIF existing.retire_reason <> next_reason THEN
            RAISE EXCEPTION 'Cash register retirement reason differs' USING ERRCODE = 'P2027';
        END IF;
        RETURN;
    END IF;
    IF p_action = 'RENAME' AND existing.name COLLATE "C" = next_name THEN
        RETURN;
    END IF;

    IF p_action = 'RETIRE'
        AND commerce.pos_cash_register_has_authorized_terminal(p_tenant, p_store, p_register) THEN
        RAISE EXCEPTION 'Cash register has an authorized POS installation' USING ERRCODE = 'P2028';
    END IF;

    event_time := clock_timestamp();
    UPDATE commerce.store_cash_register r
    SET name = next_name, state = next_state, retire_reason = next_reason,
        revision = r.revision + 1, updated_at = event_time
    WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND r.id = p_register
        AND r.revision = existing.revision AND r.state = 'ACTIVE';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Cash register precondition stale' USING ERRCODE = 'P2023';
    END IF;

    INSERT INTO commerce.store_cash_register_audit
        (tenant_id, store_id, register_id, actor_user_id, revision, occurred_at,
         action, previous_state, new_state, previous_name, new_name, reason)
    VALUES (p_tenant, p_store, p_register, commerce.context_uuid('commerce.actor_id'),
        existing.revision + 1, event_time, event_action, existing.state, next_state,
        CASE WHEN p_action = 'RENAME' THEN existing.name END,
        CASE WHEN p_action = 'RENAME' THEN next_name END, next_reason);
END;
$$;

RESET ROLE;
REVOKE CREATE ON SCHEMA commerce FROM commerce_cash_register_writer;
