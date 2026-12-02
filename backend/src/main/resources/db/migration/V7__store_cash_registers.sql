-- US-004.2: logical cash registers and their confirmed administrative events.
DO $$
DECLARE
    internal_role text;
BEGIN
    FOREACH internal_role IN ARRAY ARRAY['commerce_cash_register_reader', 'commerce_cash_register_writer'] LOOP
        IF NOT EXISTS (
            SELECT 1 FROM pg_catalog.pg_roles r
            WHERE r.rolname = internal_role AND NOT (
                r.rolcanlogin OR r.rolsuper OR r.rolcreatedb OR r.rolcreaterole OR r.rolreplication OR r.rolbypassrls
            )
        ) OR NOT EXISTS (
            SELECT 1 FROM pg_catalog.pg_auth_members m
            JOIN pg_catalog.pg_roles r ON r.oid = m.roleid
            JOIN pg_catalog.pg_roles member ON member.oid = m.member
            WHERE r.rolname = internal_role AND member.rolname = current_user
                AND m.set_option AND NOT m.inherit_option AND NOT m.admin_option
        ) OR EXISTS (
            SELECT 1 FROM pg_catalog.pg_auth_members m
            JOIN pg_catalog.pg_roles r ON r.oid = m.roleid
            JOIN pg_catalog.pg_roles member ON member.oid = m.member
            WHERE member.rolname = internal_role OR (
                r.rolname = internal_role AND (
                    member.rolname <> current_user OR NOT m.set_option OR m.inherit_option OR m.admin_option
                )
            )
        ) THEN
            RAISE EXCEPTION 'Invalid or missing cash register role %. Run product database role provisioning first.', internal_role;
        END IF;
    END LOOP;
END;
$$;

CREATE FUNCTION commerce.cash_register_valid_name(p_name text) RETURNS boolean
LANGUAGE sql IMMUTABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$
    SELECT char_length(p_name) BETWEEN 1 AND 120 AND p_name = btrim(p_name, ' ')
        AND p_name COLLATE "C" !~ U&'[\0001-\001F\007F-\009F]'
$$;

CREATE TABLE commerce.store_cash_register (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    code text COLLATE "C" NOT NULL CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{0,31}$'),
    name text COLLATE "C" NOT NULL CHECK (commerce.cash_register_valid_name(name)),
    original_name text COLLATE "C" NOT NULL CHECK (commerce.cash_register_valid_name(original_name)),
    state text NOT NULL CHECK (state IN ('ACTIVE', 'RETIRED')),
    retire_reason text CHECK (retire_reason IN ('REPLACEMENT', 'STORE_REORGANIZATION', 'OTHER')),
    revision bigint NOT NULL CHECK (revision > 0),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (tenant_id, store_id, id),
    UNIQUE (tenant_id, store_id, code),
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store (tenant_id, id) ON DELETE RESTRICT,
    CHECK ((state = 'RETIRED') = (retire_reason IS NOT NULL))
);

CREATE INDEX cash_register_active_page ON commerce.store_cash_register (tenant_id, store_id, id)
    WHERE state = 'ACTIVE';

CREATE TABLE commerce.store_cash_register_audit (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    register_id uuid NOT NULL,
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id uuid NOT NULL REFERENCES commerce.global_user(id) ON DELETE RESTRICT,
    revision bigint NOT NULL CHECK (revision > 0),
    occurred_at timestamptz NOT NULL,
    action text NOT NULL CHECK (action IN ('CREATED', 'RENAMED', 'RETIRED')),
    result text NOT NULL DEFAULT 'CONFIRMED' CHECK (result = 'CONFIRMED'),
    previous_state text CHECK (previous_state = 'ACTIVE'),
    new_state text NOT NULL CHECK (new_state IN ('ACTIVE', 'RETIRED')),
    previous_name text COLLATE "C" CHECK (commerce.cash_register_valid_name(previous_name)),
    new_name text COLLATE "C" CHECK (commerce.cash_register_valid_name(new_name)),
    reason text CHECK (reason IN ('REPLACEMENT', 'STORE_REORGANIZATION', 'OTHER')),
    UNIQUE (tenant_id, store_id, register_id, revision),
    FOREIGN KEY (tenant_id, store_id, register_id)
        REFERENCES commerce.store_cash_register (tenant_id, store_id, id) ON DELETE RESTRICT,
    CHECK ((
        (action = 'CREATED' AND revision = 1 AND previous_state IS NULL AND new_state = 'ACTIVE'
            AND previous_name IS NULL AND new_name IS NOT NULL AND reason IS NULL)
        OR (action = 'RENAMED' AND revision > 1 AND previous_state = 'ACTIVE' AND new_state = 'ACTIVE'
            AND previous_name <> new_name AND reason IS NULL)
        OR (action = 'RETIRED' AND revision > 1 AND previous_state = 'ACTIVE' AND new_state = 'RETIRED'
            AND previous_name IS NULL AND new_name IS NULL AND reason IS NOT NULL)
    ) IS TRUE)
);

CREATE INDEX cash_register_audit_page
    ON commerce.store_cash_register_audit (tenant_id, store_id, occurred_at DESC, id DESC);

ALTER TABLE commerce.store_cash_register ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_cash_register FORCE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_cash_register_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_cash_register_audit FORCE ROW LEVEL SECURITY;
REVOKE ALL ON commerce.store_cash_register, commerce.store_cash_register_audit FROM PUBLIC;

GRANT USAGE ON SCHEMA commerce TO commerce_cash_register_reader, commerce_cash_register_writer;
GRANT EXECUTE ON FUNCTION commerce.context_uuid(text)
    TO commerce_cash_register_reader, commerce_cash_register_writer;
SET LOCAL ROLE commerce_operational_reader;
GRANT EXECUTE ON FUNCTION commerce.get_operational_access(uuid, uuid)
    TO commerce_cash_register_reader, commerce_cash_register_writer;
RESET ROLE;
GRANT SELECT (id, status, access_epoch) ON commerce.global_user
    TO commerce_cash_register_reader, commerce_cash_register_writer;
-- PostgreSQL requires a column-level UPDATE privilege to acquire FOR SHARE.
GRANT UPDATE (updated_at) ON commerce.global_user TO commerce_cash_register_writer;
GRANT SELECT (tenant_id, user_id, access_epoch) ON commerce.tenant_membership
    TO commerce_cash_register_reader, commerce_cash_register_writer;
GRANT SELECT (tenant_id, store_id, user_id, status, revision) ON commerce.store_operational_assignment
    TO commerce_cash_register_reader, commerce_cash_register_writer;

CREATE POLICY cash_register_source_membership ON commerce.tenant_membership
FOR SELECT TO commerce_cash_register_reader, commerce_cash_register_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND user_id = commerce.context_uuid('commerce.actor_id'));

CREATE POLICY cash_register_source_assignment ON commerce.store_operational_assignment
FOR SELECT TO commerce_cash_register_reader, commerce_cash_register_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id')
    AND user_id = commerce.context_uuid('commerce.actor_id'));

GRANT SELECT (tenant_id, store_id, id, code, name, state, revision, created_at, updated_at)
    ON commerce.store_cash_register TO commerce_cash_register_reader, commerce_cash_register_writer;
GRANT SELECT (original_name, retire_reason) ON commerce.store_cash_register TO commerce_cash_register_writer;
GRANT INSERT (tenant_id, store_id, code, name, original_name, state, revision, created_at, updated_at)
    ON commerce.store_cash_register TO commerce_cash_register_writer;
GRANT UPDATE (name, state, retire_reason, revision, updated_at)
    ON commerce.store_cash_register TO commerce_cash_register_writer;
GRANT SELECT (tenant_id, store_id, register_id, id, actor_user_id, revision, occurred_at,
    action, result, previous_state, new_state, previous_name, new_name, reason)
    ON commerce.store_cash_register_audit TO commerce_cash_register_reader;
GRANT INSERT (tenant_id, store_id, register_id, actor_user_id, revision, occurred_at,
    action, previous_state, new_state, previous_name, new_name, reason)
    ON commerce.store_cash_register_audit TO commerce_cash_register_writer;

CREATE FUNCTION commerce.cash_register_scope(p_tenant uuid, p_store uuid) RETURNS boolean
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT p_tenant = commerce.context_uuid('commerce.tenant_id')
        AND p_store = commerce.context_uuid('commerce.store_id')
        AND commerce.context_uuid('commerce.actor_id') IS NOT NULL
$$;

CREATE POLICY cash_register_select ON commerce.store_cash_register
FOR SELECT TO commerce_cash_register_reader, commerce_cash_register_writer
USING (commerce.cash_register_scope(tenant_id, store_id));

CREATE POLICY cash_register_insert ON commerce.store_cash_register
FOR INSERT TO commerce_cash_register_writer
WITH CHECK (commerce.cash_register_scope(tenant_id, store_id));

CREATE POLICY cash_register_update ON commerce.store_cash_register
FOR UPDATE TO commerce_cash_register_writer
USING (commerce.cash_register_scope(tenant_id, store_id))
WITH CHECK (commerce.cash_register_scope(tenant_id, store_id));

CREATE POLICY cash_register_audit_select ON commerce.store_cash_register_audit
FOR SELECT TO commerce_cash_register_reader
USING (commerce.cash_register_scope(tenant_id, store_id));

CREATE POLICY cash_register_audit_insert ON commerce.store_cash_register_audit
FOR INSERT TO commerce_cash_register_writer
WITH CHECK (commerce.cash_register_scope(tenant_id, store_id)
    AND actor_user_id = commerce.context_uuid('commerce.actor_id'));

CREATE FUNCTION commerce.cash_register_instant(p_time timestamptz) RETURNS text
LANGUAGE sql STABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$
    SELECT to_char(p_time AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
$$;

CREATE FUNCTION commerce.cash_register_body(
    p_id uuid, p_code text, p_name text, p_state text, p_created timestamptz, p_updated timestamptz
) RETURNS text
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT json_build_object('id', p_id, 'code', p_code, 'name', p_name, 'state', p_state,
        'createdAt', commerce.cash_register_instant(p_created),
        'updatedAt', commerce.cash_register_instant(p_updated))::text
$$;

CREATE FUNCTION commerce.cash_register_etag(
    p_tenant uuid, p_store uuid, p_register uuid, p_role text,
    p_revision bigint, p_code text, p_name text, p_state text, p_created timestamptz, p_updated timestamptz
) RETURNS text
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT '"cr1.' || rtrim(translate(encode(sha256(convert_to((
        SELECT string_agg(octet_length(convert_to(v, 'UTF8'))::text || ':' || v, '' ORDER BY position)
        FROM unnest(ARRAY[
            'cr1', p_tenant::text, p_store::text, p_register::text, u.id::text, p_role,
            u.access_epoch::text, m.access_epoch::text,
            (CASE WHEN p_role = 'ADMIN' THEN 0 ELSE a.revision END)::text,
            p_revision::text, p_code, p_name, p_state,
            commerce.cash_register_instant(p_created), commerce.cash_register_instant(p_updated)
        ]) WITH ORDINALITY AS fields(v, position)
    ), 'UTF8')), 'base64'), '+/', '-_'), '=') || '"'
    FROM commerce.global_user u
    JOIN commerce.tenant_membership m ON m.tenant_id = p_tenant AND m.user_id = u.id
    LEFT JOIN commerce.store_operational_assignment a ON a.tenant_id = p_tenant AND a.store_id = p_store
        AND a.user_id = u.id AND a.status = 'ACTIVE'
    WHERE u.id = commerce.context_uuid('commerce.actor_id')
$$;

CREATE FUNCTION commerce.require_cash_register_access(p_tenant uuid, p_store uuid, p_access text) RETURNS text
LANGUAGE plpgsql STABLE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor_role text := commerce.get_operational_access(p_tenant, p_store);
BEGIN
    IF p_access = 'ADMIN' AND actor_role <> 'ADMIN'
        OR p_access = 'MANAGE' AND actor_role NOT IN ('ADMIN', 'RESPONSABLE_SUCURSAL') THEN
        RAISE EXCEPTION 'Cash register action denied' USING ERRCODE = 'P2002';
    END IF;
    RETURN actor_role;
END;
$$;

CREATE FUNCTION commerce.lock_cash_register_write(p_tenant uuid, p_store uuid) RETURNS text
LANGUAGE plpgsql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_cash_register_access(p_tenant, p_store, 'MANAGE');
    PERFORM pg_advisory_xact_lock(hashtextextended(p_tenant::text, 485631));
    PERFORM u.id FROM commerce.global_user u
    WHERE u.id = commerce.context_uuid('commerce.actor_id')
    FOR SHARE OF u;
    RETURN commerce.require_cash_register_access(p_tenant, p_store, 'MANAGE');
END;
$$;

CREATE FUNCTION commerce.cash_register_page_size(p_limit integer) RETURNS integer
LANGUAGE plpgsql IMMUTABLE SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 100 THEN
        RAISE EXCEPTION 'Invalid cash register page' USING ERRCODE = 'P2021';
    END IF;
    RETURN p_limit + 1;
END;
$$;

CREATE FUNCTION commerce.list_cash_registers(p_tenant uuid, p_store uuid, p_after uuid, p_limit integer)
RETURNS TABLE(body text, cursor_id uuid)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor_role text := commerce.require_cash_register_access(p_tenant, p_store, 'READ');
    page_size integer := commerce.cash_register_page_size(p_limit);
BEGIN
    RETURN QUERY SELECT commerce.cash_register_body(r.id, r.code, r.name, r.state, r.created_at, r.updated_at), r.id
    FROM commerce.store_cash_register r
    WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND (p_after IS NULL OR r.id > p_after)
        AND (actor_role <> 'OPERADOR_CAJA' OR r.state = 'ACTIVE')
    ORDER BY r.id LIMIT page_size;
END;
$$;

CREATE FUNCTION commerce.get_cash_register(p_tenant uuid, p_store uuid, p_register uuid)
RETURNS TABLE(body text, etag text)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor_role text := commerce.require_cash_register_access(p_tenant, p_store, 'READ');
BEGIN
    RETURN QUERY SELECT commerce.cash_register_body(r.id, r.code, r.name, r.state, r.created_at, r.updated_at),
        CASE WHEN actor_role <> 'OPERADOR_CAJA' THEN commerce.cash_register_etag(p_tenant, p_store, r.id,
            actor_role, r.revision, r.code, r.name, r.state, r.created_at, r.updated_at) END
    FROM commerce.store_cash_register r
    WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND r.id = p_register
        AND (actor_role <> 'OPERADOR_CAJA' OR r.state = 'ACTIVE');
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Cash register unavailable' USING ERRCODE = 'P2001';
    END IF;
END;
$$;

CREATE FUNCTION commerce.list_cash_register_history(
    p_tenant uuid, p_store uuid, p_register uuid, p_after bigint, p_limit integer
) RETURNS TABLE(body text, cursor_revision bigint)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_cash_register_access(p_tenant, p_store, 'MANAGE');
    IF NOT EXISTS (
        SELECT 1 FROM commerce.store_cash_register r
        WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND r.id = p_register
    ) THEN
        RAISE EXCEPTION 'Cash register unavailable' USING ERRCODE = 'P2001';
    END IF;
    IF p_after < 1 THEN
        RAISE EXCEPTION 'Invalid cash register cursor' USING ERRCODE = 'P2021';
    END IF;
    RETURN QUERY SELECT json_build_object('occurredAt', commerce.cash_register_instant(a.occurred_at),
        'action', a.action, 'previousState', a.previous_state, 'newState', a.new_state)::text, a.revision
    FROM commerce.store_cash_register_audit a
    WHERE a.tenant_id = p_tenant AND a.store_id = p_store AND a.register_id = p_register
        AND a.action IN ('CREATED', 'RETIRED') AND (p_after IS NULL OR a.revision < p_after)
    ORDER BY a.revision DESC LIMIT commerce.cash_register_page_size(p_limit);
END;
$$;

CREATE FUNCTION commerce.list_cash_register_audit(
    p_tenant uuid, p_store uuid, p_after_time timestamptz, p_after_id uuid, p_limit integer
) RETURNS TABLE(body text, cursor_time timestamptz, cursor_id uuid)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_cash_register_access(p_tenant, p_store, 'ADMIN');
    IF (p_after_time IS NULL) <> (p_after_id IS NULL) THEN
        RAISE EXCEPTION 'Invalid cash register cursor' USING ERRCODE = 'P2021';
    END IF;
    RETURN QUERY SELECT json_build_object('id', a.id, 'tenantId', a.tenant_id, 'storeId', a.store_id,
        'registerId', a.register_id, 'actorUserId', a.actor_user_id,
        'occurredAt', commerce.cash_register_instant(a.occurred_at), 'action', a.action, 'result', a.result,
        'previousState', a.previous_state, 'newState', a.new_state, 'previousName', a.previous_name,
        'newName', a.new_name, 'reason', a.reason)::text, a.occurred_at, a.id
    FROM commerce.store_cash_register_audit a
    WHERE a.tenant_id = p_tenant AND a.store_id = p_store
        AND (p_after_time IS NULL OR (a.occurred_at, a.id) < (p_after_time, p_after_id))
    ORDER BY a.occurred_at DESC, a.id DESC LIMIT commerce.cash_register_page_size(p_limit);
END;
$$;

CREATE FUNCTION commerce.check_cash_register_input(p_error text) RETURNS void
LANGUAGE plpgsql IMMUTABLE SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF p_error = 'UNSUPPORTED' THEN
        RAISE EXCEPTION 'Unsupported cash register content type' USING ERRCODE = 'P2024';
    ELSIF p_error IS NOT NULL THEN
        RAISE EXCEPTION 'Invalid cash register input' USING ERRCODE = 'P2021';
    END IF;
END;
$$;

CREATE FUNCTION commerce.create_cash_register(
    p_tenant uuid, p_store uuid, p_code text, p_name text, p_input_error text
) RETURNS TABLE(body text, created boolean, register_id uuid)
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    normalized_code text := translate(btrim(p_code, ' '), 'abcdefghijklmnopqrstuvwxyz', 'ABCDEFGHIJKLMNOPQRSTUVWXYZ');
    normalized_name text := btrim(p_name, ' ');
    existing record;
    new_id uuid;
    event_time timestamptz;
BEGIN
    PERFORM commerce.lock_cash_register_write(p_tenant, p_store);
    PERFORM commerce.check_cash_register_input(p_input_error);
    IF p_code IS NULL OR char_length(p_code) > 128
       OR normalized_code COLLATE "C" !~ '^[A-Z0-9][A-Z0-9_-]{0,31}$'
       OR p_name IS NULL OR char_length(p_name) > 256 OR NOT commerce.cash_register_valid_name(normalized_name) THEN
        RAISE EXCEPTION 'Invalid cash register input' USING ERRCODE = 'P2021';
    END IF;

    SELECT r.id, r.code, r.name, r.original_name, r.state, r.created_at, r.updated_at INTO existing
    FROM commerce.store_cash_register r
    WHERE r.tenant_id = p_tenant AND r.store_id = p_store AND r.code = normalized_code;
    IF FOUND THEN
        IF existing.state <> 'ACTIVE' OR existing.original_name COLLATE "C" <> normalized_name THEN
            RAISE EXCEPTION 'Cash register code unavailable' USING ERRCODE = 'P2022';
        END IF;
        RETURN QUERY SELECT commerce.cash_register_body(existing.id, existing.code, existing.name,
            existing.state, existing.created_at, existing.updated_at), false, existing.id;
        RETURN;
    END IF;

    event_time := clock_timestamp();
    INSERT INTO commerce.store_cash_register AS r
        (tenant_id, store_id, code, name, original_name, state, revision, created_at, updated_at)
    VALUES (p_tenant, p_store, normalized_code, normalized_name, normalized_name, 'ACTIVE', 1, event_time, event_time)
    RETURNING r.id INTO new_id;

    INSERT INTO commerce.store_cash_register_audit
        (tenant_id, store_id, register_id, actor_user_id, revision, occurred_at, action, new_state, new_name)
    VALUES (p_tenant, p_store, new_id, commerce.context_uuid('commerce.actor_id'), 1,
            event_time, 'CREATED', 'ACTIVE', normalized_name);

    RETURN QUERY SELECT commerce.cash_register_body(new_id, normalized_code, normalized_name, 'ACTIVE',
        event_time, event_time), true, new_id;
END;
$$;

CREATE FUNCTION commerce.change_cash_register(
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

REVOKE ALL ON FUNCTION
    commerce.cash_register_valid_name(text), commerce.cash_register_scope(uuid, uuid),
    commerce.cash_register_instant(timestamptz),
    commerce.cash_register_body(uuid, text, text, text, timestamptz, timestamptz),
    commerce.cash_register_etag(uuid, uuid, uuid, text, bigint, text, text, text, timestamptz, timestamptz),
    commerce.require_cash_register_access(uuid, uuid, text), commerce.lock_cash_register_write(uuid, uuid),
    commerce.cash_register_page_size(integer), commerce.check_cash_register_input(text),
    commerce.list_cash_registers(uuid, uuid, uuid, integer), commerce.get_cash_register(uuid, uuid, uuid),
    commerce.list_cash_register_history(uuid, uuid, uuid, bigint, integer),
    commerce.list_cash_register_audit(uuid, uuid, timestamptz, uuid, integer),
    commerce.create_cash_register(uuid, uuid, text, text, text),
    commerce.change_cash_register(uuid, uuid, uuid, text, text, text, text)
    FROM PUBLIC;

GRANT EXECUTE ON FUNCTION
    commerce.cash_register_scope(uuid, uuid), commerce.cash_register_instant(timestamptz),
    commerce.cash_register_body(uuid, text, text, text, timestamptz, timestamptz),
    commerce.cash_register_etag(uuid, uuid, uuid, text, bigint, text, text, text, timestamptz, timestamptz),
    commerce.require_cash_register_access(uuid, uuid, text)
    TO commerce_cash_register_reader, commerce_cash_register_writer;

GRANT EXECUTE ON FUNCTION commerce.cash_register_page_size(integer) TO commerce_cash_register_reader;
GRANT EXECUTE ON FUNCTION
    commerce.cash_register_valid_name(text), commerce.lock_cash_register_write(uuid, uuid),
    commerce.check_cash_register_input(text)
    TO commerce_cash_register_writer;

GRANT EXECUTE ON FUNCTION
    commerce.list_cash_registers(uuid, uuid, uuid, integer), commerce.get_cash_register(uuid, uuid, uuid),
    commerce.list_cash_register_history(uuid, uuid, uuid, bigint, integer),
    commerce.list_cash_register_audit(uuid, uuid, timestamptz, uuid, integer),
    commerce.create_cash_register(uuid, uuid, text, text, text),
    commerce.change_cash_register(uuid, uuid, uuid, text, text, text, text)
    TO commerce_app;

GRANT CREATE ON SCHEMA commerce TO commerce_cash_register_reader, commerce_cash_register_writer;
ALTER FUNCTION commerce.list_cash_registers(uuid, uuid, uuid, integer) OWNER TO commerce_cash_register_reader;
ALTER FUNCTION commerce.get_cash_register(uuid, uuid, uuid) OWNER TO commerce_cash_register_reader;
ALTER FUNCTION commerce.list_cash_register_history(uuid, uuid, uuid, bigint, integer)
    OWNER TO commerce_cash_register_reader;
ALTER FUNCTION commerce.list_cash_register_audit(uuid, uuid, timestamptz, uuid, integer)
    OWNER TO commerce_cash_register_reader;
ALTER FUNCTION commerce.create_cash_register(uuid, uuid, text, text, text) OWNER TO commerce_cash_register_writer;
ALTER FUNCTION commerce.change_cash_register(uuid, uuid, uuid, text, text, text, text) OWNER TO commerce_cash_register_writer;
REVOKE CREATE ON SCHEMA commerce FROM commerce_cash_register_reader, commerce_cash_register_writer;
