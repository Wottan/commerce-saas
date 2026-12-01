-- US-004.1: scope operational assignments and their history to an enterprise and store.
DO $$
DECLARE
    internal_role text;
BEGIN
    FOREACH internal_role IN ARRAY ARRAY[
        'commerce_operational_reader', 'commerce_operational_writer',
        'commerce_operational_identity', 'commerce_operational_membership'
    ] LOOP
        IF NOT EXISTS (
            SELECT 1 FROM pg_catalog.pg_roles r
            WHERE r.rolname = internal_role AND NOT (
                r.rolcanlogin OR r.rolsuper OR r.rolcreatedb OR r.rolcreaterole
                OR r.rolreplication OR r.rolbypassrls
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
            RAISE EXCEPTION 'Invalid or missing operational role %. Run the product database role provisioning first.', internal_role;
        END IF;
    END LOOP;
END;
$$;

ALTER TABLE commerce.global_user
    ADD COLUMN access_epoch bigint NOT NULL DEFAULT 1 CHECK (access_epoch > 0);
ALTER TABLE commerce.tenant_membership
    ADD COLUMN access_epoch bigint NOT NULL DEFAULT 1 CHECK (access_epoch > 0);

-- Preserve the V5 privileges on the original columns without exposing or accepting epochs.
REVOKE SELECT ON commerce.global_user
    FROM commerce_app, commerce_operator, commerce_tenant_discovery, commerce_tenant_mutator;
GRANT SELECT (id, status, created_at, updated_at) ON commerce.global_user
    TO commerce_app, commerce_operator, commerce_tenant_discovery, commerce_tenant_mutator;
REVOKE INSERT ON commerce.global_user FROM commerce_operator;
GRANT INSERT (id, status, created_at, updated_at) ON commerce.global_user TO commerce_operator;

REVOKE SELECT ON commerce.tenant_membership FROM commerce_app, commerce_tenant_discovery, commerce_tenant_mutator;
GRANT SELECT (tenant_id, user_id, role, status, created_at, updated_at) ON commerce.tenant_membership
    TO commerce_app, commerce_tenant_discovery, commerce_tenant_mutator;
REVOKE INSERT ON commerce.tenant_membership FROM commerce_tenant_mutator;
GRANT INSERT (tenant_id, user_id, role, status, created_at, updated_at) ON commerce.tenant_membership
    TO commerce_tenant_mutator;

CREATE TABLE commerce.store_operational_assignment (
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    user_id uuid NOT NULL,
    role text NOT NULL CHECK (role IN ('RESPONSABLE_SUCURSAL', 'OPERADOR_CAJA')),
    status text NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    revision bigint NOT NULL CHECK (revision > 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (tenant_id, store_id, user_id),
    FOREIGN KEY (tenant_id, store_id) REFERENCES commerce.store (tenant_id, id),
    FOREIGN KEY (tenant_id, user_id) REFERENCES commerce.tenant_membership (tenant_id, user_id)
);

CREATE INDEX operational_assignment_active_user
    ON commerce.store_operational_assignment (user_id, tenant_id, store_id) WHERE status = 'ACTIVE';

CREATE TABLE commerce.store_operational_audit (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL,
    store_id uuid NOT NULL,
    target_user_id uuid NOT NULL,
    revision bigint NOT NULL CHECK (revision > 0),
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    actor_user_id uuid REFERENCES commerce.global_user (id),
    operator_name text,
    action text NOT NULL CHECK (action IN ('GRANTED', 'CHANGED', 'REVOKED')),
    reason text CHECK (reason IN (
        'CHANGE_OF_DUTIES', 'ACCESS_REVIEW', 'SECURITY', 'MEMBERSHIP_REVOKED', 'PROMOTED_TO_ADMIN', 'GLOBAL_SUSPENSION'
    )),
    previous_role text CHECK (previous_role IN ('RESPONSABLE_SUCURSAL', 'OPERADOR_CAJA')),
    new_role text CHECK (new_role IN ('RESPONSABLE_SUCURSAL', 'OPERADOR_CAJA')),
    UNIQUE (tenant_id, store_id, target_user_id, revision),
    FOREIGN KEY (tenant_id, store_id, target_user_id)
        REFERENCES commerce.store_operational_assignment (tenant_id, store_id, user_id),
    CHECK ((actor_user_id IS NOT NULL) <> (operator_name IS NOT NULL)),
    CHECK (
        (action = 'GRANTED' AND previous_role IS NULL AND new_role IS NOT NULL AND reason IS NULL)
        OR (action = 'CHANGED' AND previous_role IS NOT NULL AND new_role IS NOT NULL
            AND previous_role <> new_role AND reason IS NULL)
        OR (action = 'REVOKED' AND previous_role IS NOT NULL AND new_role IS NULL AND reason IS NOT NULL)
    )
);

CREATE INDEX operational_audit_page
    ON commerce.store_operational_audit (tenant_id, store_id, occurred_at DESC, id DESC);

ALTER TABLE commerce.store_operational_assignment ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_operational_assignment FORCE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_operational_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.store_operational_audit FORCE ROW LEVEL SECURITY;

GRANT USAGE ON SCHEMA commerce TO commerce_operational_reader, commerce_operational_writer,
    commerce_operational_identity, commerce_operational_membership;
GRANT EXECUTE ON FUNCTION commerce.context_uuid(text) TO commerce_operational_reader, commerce_operational_writer,
    commerce_operational_identity, commerce_operational_membership;

GRANT SELECT (id, status, access_epoch) ON commerce.global_user
    TO commerce_operational_reader, commerce_operational_writer;
-- PostgreSQL requires UPDATE privilege on at least one column for FOR SHARE.
GRANT UPDATE (updated_at) ON commerce.global_user TO commerce_operational_writer;
GRANT SELECT (tenant_id, user_id, role, status, access_epoch) ON commerce.tenant_membership
    TO commerce_operational_reader, commerce_operational_writer;
GRANT SELECT (tenant_id, id) ON commerce.store TO commerce_operational_reader, commerce_operational_writer;

CREATE POLICY operational_source_membership ON commerce.tenant_membership
FOR SELECT TO commerce_operational_reader, commerce_operational_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY operational_source_store ON commerce.store
FOR SELECT TO commerce_operational_reader, commerce_operational_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

GRANT SELECT (tenant_id, store_id, user_id, role, status, revision)
    ON commerce.store_operational_assignment TO commerce_operational_reader, commerce_operational_writer,
        commerce_operational_identity, commerce_operational_membership;
GRANT INSERT (tenant_id, store_id, user_id, role, status, revision) ON commerce.store_operational_assignment
    TO commerce_operational_writer;
GRANT UPDATE (role, status, revision, updated_at) ON commerce.store_operational_assignment TO commerce_operational_writer;
GRANT UPDATE (status, revision, updated_at) ON commerce.store_operational_assignment
    TO commerce_operational_identity, commerce_operational_membership;
GRANT INSERT (tenant_id, store_id, target_user_id, revision, actor_user_id, action, reason, previous_role, new_role)
    ON commerce.store_operational_audit TO commerce_operational_writer, commerce_operational_membership;
GRANT INSERT (tenant_id, store_id, target_user_id, revision, operator_name, action, reason, previous_role)
    ON commerce.store_operational_audit TO commerce_operational_identity;
GRANT SELECT (id, tenant_id, store_id, target_user_id, occurred_at, actor_user_id, action, reason, previous_role, new_role)
    ON commerce.store_operational_audit TO commerce_operational_reader;

CREATE POLICY operational_assignment_web_read ON commerce.store_operational_assignment
FOR SELECT TO commerce_operational_reader, commerce_operational_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY operational_assignment_web_create ON commerce.store_operational_assignment
FOR INSERT TO commerce_operational_writer
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY operational_assignment_web_update ON commerce.store_operational_assignment
FOR UPDATE TO commerce_operational_writer
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL)
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY operational_audit_web_insert ON commerce.store_operational_audit FOR INSERT TO commerce_operational_writer
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id') AND store_id = commerce.context_uuid('commerce.store_id')
    AND actor_user_id = commerce.context_uuid('commerce.actor_id') AND operator_name IS NULL);

CREATE POLICY operational_audit_web_read ON commerce.store_operational_audit FOR SELECT TO commerce_operational_reader
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND store_id = commerce.context_uuid('commerce.store_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY operational_assignment_identity_read ON commerce.store_operational_assignment
FOR SELECT TO commerce_operational_identity
USING (user_id = commerce.context_uuid('commerce.operational_transition_user'));

CREATE POLICY operational_assignment_identity_update ON commerce.store_operational_assignment
FOR UPDATE TO commerce_operational_identity
USING (user_id = commerce.context_uuid('commerce.operational_transition_user') AND status = 'ACTIVE')
WITH CHECK (user_id = commerce.context_uuid('commerce.operational_transition_user') AND status = 'REVOKED');

CREATE POLICY operational_audit_identity_insert ON commerce.store_operational_audit
FOR INSERT TO commerce_operational_identity
WITH CHECK (target_user_id = commerce.context_uuid('commerce.operational_transition_user')
    AND operator_name = session_user AND actor_user_id IS NULL AND action = 'REVOKED' AND reason = 'GLOBAL_SUSPENSION');

CREATE POLICY operational_assignment_membership_read ON commerce.store_operational_assignment
FOR SELECT TO commerce_operational_membership
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND user_id = commerce.context_uuid('commerce.operational_transition_user'));

CREATE POLICY operational_assignment_membership_update ON commerce.store_operational_assignment
FOR UPDATE TO commerce_operational_membership
USING (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND user_id = commerce.context_uuid('commerce.operational_transition_user') AND status = 'ACTIVE')
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND user_id = commerce.context_uuid('commerce.operational_transition_user') AND status = 'REVOKED');

CREATE POLICY operational_audit_membership_insert ON commerce.store_operational_audit
FOR INSERT TO commerce_operational_membership
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id')
    AND target_user_id = commerce.context_uuid('commerce.operational_transition_user')
    AND actor_user_id = commerce.context_uuid('commerce.actor_id') AND operator_name IS NULL
    AND action = 'REVOKED' AND reason IN ('MEMBERSHIP_REVOKED', 'PROMOTED_TO_ADMIN'));

CREATE FUNCTION commerce.bump_global_access_epoch() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF NEW.status IS DISTINCT FROM OLD.status THEN
        NEW.access_epoch := OLD.access_epoch + 1;
    ELSE
        NEW.access_epoch := OLD.access_epoch;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION commerce.bump_membership_access_epoch() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF (NEW.role, NEW.status) IS DISTINCT FROM (OLD.role, OLD.status) THEN
        NEW.access_epoch := OLD.access_epoch + 1;
    ELSE
        NEW.access_epoch := OLD.access_epoch;
    END IF;
    RETURN NEW;
END;
$$;

CREATE FUNCTION commerce.withdraw_suspended_operational_assignments() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    previous_user text := coalesce(current_setting('commerce.operational_transition_user', true), '');
BEGIN
    PERFORM set_config('commerce.operational_transition_user', NEW.id::text, true);
    WITH withdrawn AS (
        UPDATE commerce.store_operational_assignment a
        SET status = 'REVOKED', revision = a.revision + 1, updated_at = clock_timestamp()
        WHERE a.user_id = NEW.id AND a.status = 'ACTIVE'
        RETURNING a.tenant_id, a.store_id, a.user_id, a.revision, a.role
    )
    INSERT INTO commerce.store_operational_audit (
        tenant_id, store_id, target_user_id, revision, operator_name, action, reason, previous_role
    )
    SELECT tenant_id, store_id, user_id, revision, session_user, 'REVOKED', 'GLOBAL_SUSPENSION', role
    FROM withdrawn;
    PERFORM set_config('commerce.operational_transition_user', previous_user, true);
    RETURN NULL;
END;
$$;

CREATE FUNCTION commerce.withdraw_ineligible_operational_assignments() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    previous_user text := coalesce(current_setting('commerce.operational_transition_user', true), '');
    actor uuid := commerce.context_uuid('commerce.actor_id');
    transition_reason text := CASE WHEN NEW.status = 'REVOKED' THEN 'MEMBERSHIP_REVOKED' ELSE 'PROMOTED_TO_ADMIN' END;
BEGIN
    IF actor IS NULL OR NEW.tenant_id IS DISTINCT FROM commerce.context_uuid('commerce.tenant_id') THEN
        RAISE EXCEPTION 'Missing membership transition context';
    END IF;
    PERFORM set_config('commerce.operational_transition_user', NEW.user_id::text, true);
    WITH withdrawn AS (
        UPDATE commerce.store_operational_assignment a
        SET status = 'REVOKED', revision = a.revision + 1, updated_at = clock_timestamp()
        WHERE a.tenant_id = NEW.tenant_id AND a.user_id = NEW.user_id AND a.status = 'ACTIVE'
        RETURNING a.tenant_id, a.store_id, a.user_id, a.revision, a.role
    )
    INSERT INTO commerce.store_operational_audit (
        tenant_id, store_id, target_user_id, revision, actor_user_id, action, reason, previous_role
    )
    SELECT tenant_id, store_id, user_id, revision, actor, 'REVOKED', transition_reason, role
    FROM withdrawn;
    PERFORM set_config('commerce.operational_transition_user', previous_user, true);
    RETURN NULL;
END;
$$;

CREATE TRIGGER global_access_epoch BEFORE UPDATE ON commerce.global_user
FOR EACH ROW EXECUTE FUNCTION commerce.bump_global_access_epoch();
CREATE TRIGGER membership_access_epoch BEFORE UPDATE ON commerce.tenant_membership
FOR EACH ROW EXECUTE FUNCTION commerce.bump_membership_access_epoch();

CREATE TRIGGER operational_global_suspension AFTER UPDATE ON commerce.global_user
FOR EACH ROW WHEN (OLD.status = 'ACTIVE' AND NEW.status = 'SUSPENDED')
EXECUTE FUNCTION commerce.withdraw_suspended_operational_assignments();
CREATE TRIGGER operational_membership_ineligible AFTER UPDATE ON commerce.tenant_membership
FOR EACH ROW WHEN (OLD.role = 'MEMBER' AND OLD.status = 'ACTIVE' AND (NEW.role <> 'MEMBER' OR NEW.status <> 'ACTIVE'))
EXECUTE FUNCTION commerce.withdraw_ineligible_operational_assignments();

CREATE FUNCTION commerce.require_operational_tenant(
    p_tenant uuid, p_store uuid, p_admin boolean
) RETURNS text
LANGUAGE plpgsql STABLE SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor uuid := commerce.context_uuid('commerce.actor_id');
    membership_role text;
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM commerce.global_user u WHERE u.id = actor AND u.status = 'ACTIVE'
    ) THEN
        RAISE EXCEPTION 'Active session required' USING ERRCODE = 'P2010';
    END IF;
    IF p_tenant IS NULL OR p_tenant IS DISTINCT FROM commerce.context_uuid('commerce.tenant_id')
        OR p_store IS NULL OR p_store IS DISTINCT FROM commerce.context_uuid('commerce.store_id') THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;
    SELECT m.role INTO membership_role FROM commerce.tenant_membership m
    WHERE m.tenant_id = p_tenant AND m.user_id = actor AND m.status = 'ACTIVE';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;
    IF p_admin AND membership_role <> 'ADMIN' THEN
        RAISE EXCEPTION 'Administrative role required' USING ERRCODE = 'P2002';
    END IF;
    RETURN membership_role;
END;
$$;

CREATE FUNCTION commerce.require_operational_store(p_tenant uuid, p_store uuid) RETURNS void
LANGUAGE plpgsql STABLE SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM commerce.store s WHERE s.tenant_id = p_tenant AND s.id = p_store) THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;
END;
$$;

CREATE FUNCTION commerce.get_operational_access(p_tenant uuid, p_store uuid) RETURNS text
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor_role text := commerce.require_operational_tenant(p_tenant, p_store, false);
    operational_role text;
BEGIN
    PERFORM commerce.require_operational_store(p_tenant, p_store);
    IF actor_role = 'ADMIN' THEN
        RETURN actor_role;
    END IF;
    SELECT a.role INTO operational_role
    FROM commerce.store_operational_assignment a
    WHERE a.tenant_id = p_tenant AND a.store_id = p_store
        AND a.user_id = commerce.context_uuid('commerce.actor_id') AND a.status = 'ACTIVE';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;
    RETURN operational_role;
END;
$$;

-- Use fixed field order and a byte length prefix for every canonical field.
CREATE FUNCTION commerce.operational_assignment_etag(
    p_tenant uuid, p_store uuid, p_actor uuid, p_target uuid, p_state text, p_role text,
    p_actor_epoch bigint, p_actor_membership_epoch bigint,
    p_target_epoch bigint, p_target_membership_epoch bigint, p_revision bigint
) RETURNS text
LANGUAGE sql IMMUTABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT '"v1.' || rtrim(translate(encode(sha256(convert_to(
        'commerce-operational-assignment-v1:' || (
            SELECT string_agg(octet_length(v)::text || ':' || v, '' ORDER BY field_order)
            FROM unnest(ARRAY[
                p_tenant::text, p_store::text, p_actor::text, p_target::text,
                json_build_object('userId', p_target, 'state', p_state, 'role', p_role)::text,
                p_actor_epoch::text, p_actor_membership_epoch::text,
                p_target_epoch::text, p_target_membership_epoch::text, p_revision::text
            ]) WITH ORDINALITY AS fields(v, field_order)
        ), 'UTF8')), 'base64'), '+/', '-_'), '=') || '"'
$$;

-- Shared snapshot read for GET and the conditional update after locking.
CREATE FUNCTION commerce.read_operational_assignment(
    p_tenant uuid, p_store uuid, p_target uuid
) RETURNS TABLE(state text, role text, revision bigint, eligible boolean, etag text)
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT coalesce(a.status, 'ABSENT'), CASE WHEN a.status = 'ACTIVE' THEN a.role END,
        coalesce(a.revision, 0), tm.role = 'MEMBER' AND tm.status = 'ACTIVE' AND tu.status = 'ACTIVE',
        commerce.operational_assignment_etag(
            p_tenant, p_store, am.user_id, p_target, coalesce(a.status, 'ABSENT'),
            CASE WHEN a.status = 'ACTIVE' THEN a.role END,
            au.access_epoch, am.access_epoch, tu.access_epoch, tm.access_epoch, coalesce(a.revision, 0)
        )
    FROM commerce.tenant_membership am
    JOIN commerce.global_user au ON au.id = am.user_id
    JOIN commerce.tenant_membership tm ON tm.tenant_id = am.tenant_id AND tm.user_id = p_target
    JOIN commerce.global_user tu ON tu.id = tm.user_id
    LEFT JOIN commerce.store_operational_assignment a
        ON a.tenant_id = tm.tenant_id AND a.user_id = tm.user_id AND a.store_id = p_store
    WHERE am.tenant_id = p_tenant AND am.user_id = commerce.context_uuid('commerce.actor_id')
$$;

CREATE FUNCTION commerce.get_operational_assignment(
    p_tenant uuid, p_store uuid, p_target uuid
) RETURNS TABLE(state text, role text, etag text)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    PERFORM commerce.require_operational_store(p_tenant, p_store);
    RETURN QUERY SELECT a.state, a.role, a.etag
    FROM commerce.read_operational_assignment(p_tenant, p_store, p_target) a;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;
END;
$$;

CREATE FUNCTION commerce.list_operational_assignments(
    p_tenant uuid, p_store uuid, p_after uuid, p_limit integer
) RETURNS TABLE(user_id uuid, role text)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    PERFORM commerce.require_operational_store(p_tenant, p_store);
    IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 101 THEN
        RAISE EXCEPTION 'Invalid page limit' USING ERRCODE = '22023';
    END IF;
    RETURN QUERY
    SELECT a.user_id, a.role
    FROM commerce.store_operational_assignment a
    WHERE a.tenant_id = p_tenant AND a.store_id = p_store AND a.status = 'ACTIVE'
        AND (p_after IS NULL OR a.user_id > p_after)
    ORDER BY a.user_id
    LIMIT p_limit;
END;
$$;

CREATE FUNCTION commerce.list_operational_audit(
    p_tenant uuid, p_store uuid, p_after_time timestamptz, p_after_id uuid, p_limit integer
) RETURNS TABLE(
    id uuid, occurred_at timestamptz, actor_kind text, actor_user_id uuid, target_user_id uuid,
    action text, reason text, result text, previous_role text, new_role text
)
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    PERFORM commerce.require_operational_store(p_tenant, p_store);
    IF p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 101 OR (p_after_time IS NULL) <> (p_after_id IS NULL) THEN
        RAISE EXCEPTION 'Invalid audit page' USING ERRCODE = '22023';
    END IF;
    RETURN QUERY
    SELECT e.id, e.occurred_at, CASE WHEN e.actor_user_id IS NULL THEN 'OPERATOR' ELSE 'GLOBAL_USER' END,
        e.actor_user_id, e.target_user_id, e.action, e.reason, 'CONFIRMED'::text, e.previous_role, e.new_role
    FROM commerce.store_operational_audit e
    WHERE e.tenant_id = p_tenant AND e.store_id = p_store
        AND (p_after_time IS NULL OR (e.occurred_at, e.id) < (p_after_time, p_after_id))
    ORDER BY e.occurred_at DESC, e.id DESC
    LIMIT p_limit;
END;
$$;

CREATE FUNCTION commerce.change_operational_assignment(
    p_tenant uuid, p_store uuid, p_target uuid, p_if_match text, p_action text, p_role text, p_reason text
) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor uuid := commerce.context_uuid('commerce.actor_id');
    current_assignment record;
    next_revision bigint;
    next_status text;
    next_role text;
    event_action text;
BEGIN
    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    -- Use V5's advisory key without locking the actor before the ordered pair.
    PERFORM pg_advisory_xact_lock(hashtextextended(p_tenant::text, 485631));
    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    PERFORM commerce.require_operational_store(p_tenant, p_store);

    IF NOT EXISTS (
        SELECT 1 FROM commerce.tenant_membership m WHERE m.tenant_id = p_tenant AND m.user_id = p_target
    ) THEN
        PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;

    PERFORM u.id FROM commerce.global_user u
    WHERE u.id IN (actor, p_target) ORDER BY u.id FOR SHARE OF u;

    PERFORM commerce.require_operational_tenant(p_tenant, p_store, true);
    PERFORM commerce.require_operational_store(p_tenant, p_store);
    SELECT a.* INTO current_assignment
    FROM commerce.read_operational_assignment(p_tenant, p_store, p_target) a;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Operational resource unavailable' USING ERRCODE = 'P2001';
    END IF;

    IF p_action IS NULL OR p_action NOT IN ('ASSIGN', 'REVOKE')
        OR (p_action = 'ASSIGN' AND (p_role IS NULL OR p_role NOT IN ('RESPONSABLE_SUCURSAL', 'OPERADOR_CAJA') OR p_reason IS NOT NULL))
        OR (p_action = 'REVOKE' AND (p_reason IS NULL OR p_reason NOT IN ('CHANGE_OF_DUTIES', 'ACCESS_REVIEW', 'SECURITY')
            OR p_role IS NOT NULL)) THEN
        RAISE EXCEPTION 'Invalid assignment command' USING ERRCODE = '22023';
    END IF;
    IF p_if_match IS NULL THEN
        RAISE EXCEPTION 'Assignment precondition required' USING ERRCODE = 'P2011';
    END IF;
    IF octet_length(p_if_match) > 256 OR p_if_match COLLATE "C" !~ '^"[!#-~]*"$' THEN
        RAISE EXCEPTION 'Invalid assignment precondition' USING ERRCODE = '22023';
    END IF;
    IF p_if_match <> current_assignment.etag THEN
        RAISE EXCEPTION 'Assignment precondition failed' USING ERRCODE = 'P2012';
    END IF;

    IF p_action = 'ASSIGN' THEN
        IF NOT current_assignment.eligible THEN
            RAISE EXCEPTION 'Assignment target is not eligible' USING ERRCODE = 'P2004';
        ELSIF current_assignment.state = 'ACTIVE' AND current_assignment.role = p_role THEN
            RETURN;
        END IF;
        next_status := 'ACTIVE';
        next_role := p_role;
        event_action := CASE WHEN current_assignment.state = 'ACTIVE' THEN 'CHANGED' ELSE 'GRANTED' END;
    ELSE
        IF current_assignment.state = 'ABSENT' THEN
            RAISE EXCEPTION 'Assignment absent' USING ERRCODE = 'P2013';
        ELSIF current_assignment.state = 'REVOKED' THEN
            RETURN;
        END IF;
        next_status := 'REVOKED';
        next_role := current_assignment.role;
        event_action := 'REVOKED';
    END IF;

    next_revision := current_assignment.revision + 1;
    IF current_assignment.revision = 0 THEN
        INSERT INTO commerce.store_operational_assignment (tenant_id, store_id, user_id, role, status, revision)
        VALUES (p_tenant, p_store, p_target, next_role, next_status, next_revision)
        ON CONFLICT (tenant_id, store_id, user_id) DO NOTHING;
    ELSE
        UPDATE commerce.store_operational_assignment a
        SET role = next_role, status = next_status, revision = next_revision, updated_at = clock_timestamp()
        WHERE a.tenant_id = p_tenant AND a.store_id = p_store AND a.user_id = p_target
            AND a.revision = current_assignment.revision;
    END IF;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Assignment precondition failed' USING ERRCODE = 'P2012';
    END IF;

    INSERT INTO commerce.store_operational_audit (
        tenant_id, store_id, target_user_id, revision, actor_user_id, action, reason, previous_role, new_role
    )
    VALUES (
        p_tenant, p_store, p_target, next_revision, actor, event_action, p_reason, current_assignment.role,
        CASE WHEN next_status = 'ACTIVE' THEN next_role END
    );
END;
$$;

REVOKE ALL ON FUNCTION commerce.bump_global_access_epoch(), commerce.bump_membership_access_epoch(),
    commerce.withdraw_suspended_operational_assignments(), commerce.withdraw_ineligible_operational_assignments(),
    commerce.require_operational_tenant(uuid, uuid, boolean), commerce.require_operational_store(uuid, uuid),
    commerce.operational_assignment_etag(uuid, uuid, uuid, uuid, text, text, bigint, bigint, bigint, bigint, bigint),
    commerce.read_operational_assignment(uuid, uuid, uuid),
    commerce.get_operational_access(uuid, uuid), commerce.get_operational_assignment(uuid, uuid, uuid),
    commerce.list_operational_assignments(uuid, uuid, uuid, integer),
    commerce.list_operational_audit(uuid, uuid, timestamptz, uuid, integer),
    commerce.change_operational_assignment(uuid, uuid, uuid, text, text, text, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION commerce.require_operational_tenant(uuid, uuid, boolean),
    commerce.require_operational_store(uuid, uuid), commerce.read_operational_assignment(uuid, uuid, uuid),
    commerce.operational_assignment_etag(uuid, uuid, uuid, uuid, text, text, bigint, bigint, bigint, bigint, bigint)
    TO commerce_operational_reader, commerce_operational_writer;

GRANT EXECUTE ON FUNCTION commerce.get_operational_access(uuid, uuid),
    commerce.get_operational_assignment(uuid, uuid, uuid),
    commerce.list_operational_assignments(uuid, uuid, uuid, integer),
    commerce.list_operational_audit(uuid, uuid, timestamptz, uuid, integer),
    commerce.change_operational_assignment(uuid, uuid, uuid, text, text, text, text) TO commerce_app;

GRANT CREATE ON SCHEMA commerce TO commerce_operational_reader, commerce_operational_writer,
    commerce_operational_identity, commerce_operational_membership;
ALTER FUNCTION commerce.get_operational_access(uuid, uuid) OWNER TO commerce_operational_reader;
ALTER FUNCTION commerce.get_operational_assignment(uuid, uuid, uuid) OWNER TO commerce_operational_reader;
ALTER FUNCTION commerce.list_operational_assignments(uuid, uuid, uuid, integer) OWNER TO commerce_operational_reader;
ALTER FUNCTION commerce.list_operational_audit(uuid, uuid, timestamptz, uuid, integer) OWNER TO commerce_operational_reader;
ALTER FUNCTION commerce.change_operational_assignment(uuid, uuid, uuid, text, text, text, text)
    OWNER TO commerce_operational_writer;
ALTER FUNCTION commerce.withdraw_suspended_operational_assignments() OWNER TO commerce_operational_identity;
ALTER FUNCTION commerce.withdraw_ineligible_operational_assignments() OWNER TO commerce_operational_membership;
REVOKE CREATE ON SCHEMA commerce FROM commerce_operational_reader, commerce_operational_writer,
    commerce_operational_identity, commerce_operational_membership;
