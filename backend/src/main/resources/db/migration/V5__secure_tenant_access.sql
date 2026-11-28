-- Give the application the US-002 privileges it needs after separating Flyway credentials.
GRANT USAGE ON SCHEMA commerce TO commerce_app, commerce_operator, commerce_tenant_discovery, commerce_tenant_mutator;
GRANT SELECT ON commerce.global_user, commerce.external_identity TO commerce_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON commerce.spring_session, commerce.spring_session_attributes,
    commerce.oidc_transaction TO commerce_app;
GRANT SELECT, INSERT ON commerce.global_user, commerce.external_identity TO commerce_operator;
GRANT UPDATE (status, updated_at) ON commerce.global_user TO commerce_operator;
GRANT INSERT ON commerce.identity_audit TO commerce_operator;
GRANT USAGE ON SEQUENCE commerce.identity_audit_id_seq TO commerce_operator;
GRANT EXECUTE ON FUNCTION commerce.provision_global_user(text, text), commerce.suspend_global_user(uuid)
    TO commerce_operator;

GRANT SELECT ON commerce.tenant, commerce.store, commerce.tenant_membership TO commerce_app;
GRANT INSERT (tenant_id, id, code, name), UPDATE (code, name, updated_at) ON commerce.store TO commerce_app;
GRANT SELECT ON commerce.tenant, commerce.tenant_membership, commerce.global_user TO commerce_tenant_discovery;
GRANT SELECT ON commerce.global_user, commerce.tenant_membership TO commerce_tenant_mutator;
-- FOR SHARE requires an UPDATE privilege, even though neither controlled operation updates global users.
GRANT UPDATE (updated_at) ON commerce.global_user TO commerce_tenant_mutator;
GRANT INSERT ON commerce.tenant, commerce.tenant_membership, commerce.tenant_access_audit TO commerce_tenant_mutator;
GRANT UPDATE (role, status, updated_at) ON commerce.tenant_membership TO commerce_tenant_mutator;
GRANT USAGE ON SEQUENCE commerce.tenant_access_audit_id_seq TO commerce_tenant_mutator;
GRANT SELECT ON commerce.tenant_access_audit TO commerce_operator;

CREATE FUNCTION commerce.context_uuid(p_setting text) RETURNS uuid
LANGUAGE sql STABLE SET search_path = pg_catalog, pg_temp
AS $$
    SELECT CASE WHEN value COLLATE "C" ~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
                THEN value::uuid END
    FROM (SELECT current_setting(p_setting, true)) AS context(value)
$$;
REVOKE ALL ON FUNCTION commerce.context_uuid(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION commerce.context_uuid(text) TO commerce_app, commerce_tenant_discovery, commerce_tenant_mutator;

ALTER TABLE commerce.tenant ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.tenant FORCE ROW LEVEL SECURITY;
ALTER TABLE commerce.store ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.store FORCE ROW LEVEL SECURITY;
ALTER TABLE commerce.tenant_membership ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.tenant_membership FORCE ROW LEVEL SECURITY;
ALTER TABLE commerce.tenant_access_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE commerce.tenant_access_audit FORCE ROW LEVEL SECURITY;

CREATE POLICY tenant_runtime_read ON commerce.tenant FOR SELECT TO commerce_app
USING (id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY store_runtime_read ON commerce.store FOR SELECT TO commerce_app
USING (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY store_runtime_create ON commerce.store FOR INSERT TO commerce_app
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY store_runtime_update ON commerce.store FOR UPDATE TO commerce_app
USING (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL)
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY membership_runtime_read ON commerce.tenant_membership FOR SELECT TO commerce_app
USING (tenant_id = commerce.context_uuid('commerce.tenant_id') AND commerce.context_uuid('commerce.actor_id') IS NOT NULL);

CREATE POLICY membership_discovery ON commerce.tenant_membership FOR SELECT TO commerce_tenant_discovery
USING (user_id = commerce.context_uuid('commerce.actor_id') AND status = 'ACTIVE');

CREATE POLICY tenant_discovery ON commerce.tenant FOR SELECT TO commerce_tenant_discovery
USING (EXISTS (SELECT 1 FROM commerce.tenant_membership m WHERE m.tenant_id = tenant.id));

CREATE POLICY tenant_mutator_create ON commerce.tenant FOR INSERT TO commerce_tenant_mutator
WITH CHECK (id = commerce.context_uuid('commerce.tenant_id'));

CREATE POLICY membership_mutator_read ON commerce.tenant_membership FOR SELECT TO commerce_tenant_mutator
USING (tenant_id = commerce.context_uuid('commerce.tenant_id'));

CREATE POLICY membership_mutator_create ON commerce.tenant_membership FOR INSERT TO commerce_tenant_mutator
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id'));

CREATE POLICY membership_mutator_update ON commerce.tenant_membership FOR UPDATE TO commerce_tenant_mutator
USING (tenant_id = commerce.context_uuid('commerce.tenant_id'))
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id'));

CREATE POLICY audit_mutator_create ON commerce.tenant_access_audit FOR INSERT TO commerce_tenant_mutator
WITH CHECK (tenant_id = commerce.context_uuid('commerce.tenant_id') AND (
    (actor_user_id = commerce.context_uuid('commerce.actor_id') AND operator_name IS NULL)
    OR (actor_user_id IS NULL AND operator_name = SESSION_USER)
));

CREATE POLICY audit_operator_read ON commerce.tenant_access_audit FOR SELECT TO commerce_operator
USING (operator_name = SESSION_USER);

CREATE FUNCTION commerce.list_my_tenants(p_after uuid, p_limit integer)
RETURNS TABLE(tenant_id uuid, name varchar, role varchar)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    SELECT t.id, t.name, m.role
    FROM commerce.tenant_membership m
    JOIN commerce.tenant t ON t.id = m.tenant_id
    JOIN commerce.global_user u ON u.id = m.user_id AND u.status = 'ACTIVE'
    WHERE (p_after IS NULL OR t.id > p_after)
    ORDER BY t.id
    LIMIT least(greatest(p_limit, 0), 101)
$$;

CREATE FUNCTION commerce.resolve_tenant(p_tenant uuid)
RETURNS TABLE(tenant_id uuid, name varchar, role varchar)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
    SELECT t.id, t.name, m.role
    FROM commerce.tenant_membership m
    JOIN commerce.tenant t ON t.id = m.tenant_id
    JOIN commerce.global_user u ON u.id = m.user_id AND u.status = 'ACTIVE'
    WHERE t.id = p_tenant
$$;

CREATE FUNCTION commerce.lock_tenant(p_tenant uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor uuid := commerce.context_uuid('commerce.actor_id');
BEGIN
    IF actor IS NULL OR p_tenant IS NULL OR p_tenant IS DISTINCT FROM commerce.context_uuid('commerce.tenant_id') THEN
        RAISE EXCEPTION 'Tenant unavailable' USING ERRCODE = 'P2001';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_tenant::text, 485631));
    PERFORM 1 FROM commerce.global_user u WHERE u.id = actor FOR SHARE;
END;
$$;

CREATE FUNCTION commerce.provision_tenant(p_name text, p_first_admin uuid) RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    new_tenant uuid := gen_random_uuid();
    previous_context text := coalesce(current_setting('commerce.tenant_id', true), '');
    normalized_name text := regexp_replace(p_name, '^[[:space:]]+|[[:space:]]+$', '', 'g');
BEGIN
    IF normalized_name IS NULL OR char_length(normalized_name) NOT BETWEEN 1 AND 120 THEN
        RAISE EXCEPTION 'Invalid tenant name' USING ERRCODE = '22023';
    END IF;
    PERFORM 1 FROM commerce.global_user u WHERE u.id = p_first_admin AND u.status = 'ACTIVE' FOR SHARE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'First administrator is not eligible' USING ERRCODE = 'P2004';
    END IF;
    PERFORM set_config('commerce.tenant_id', new_tenant::text, true);
    INSERT INTO commerce.tenant (id, name) VALUES (new_tenant, normalized_name);
    INSERT INTO commerce.tenant_membership (tenant_id, user_id, role, status)
    VALUES (new_tenant, p_first_admin, 'ADMIN', 'ACTIVE');
    INSERT INTO commerce.tenant_access_audit (
        tenant_id, operator_name, target_user_id, action, resulting_role, resulting_status
    ) VALUES (new_tenant, SESSION_USER, p_first_admin, 'PROVISIONED', 'ADMIN', 'ACTIVE');
    PERFORM set_config('commerce.tenant_id', previous_context, true);
    RETURN new_tenant;
END;
$$;

CREATE FUNCTION commerce.change_membership(p_tenant uuid, p_target uuid, p_role text, p_revoke boolean)
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    actor uuid := commerce.context_uuid('commerce.actor_id');
    existing_role text;
    existing_status text;
    actor_role text;
    next_role text;
    next_status text;
BEGIN
    IF actor IS NULL OR p_tenant IS NULL OR p_tenant IS DISTINCT FROM commerce.context_uuid('commerce.tenant_id') THEN
        RAISE EXCEPTION 'Tenant unavailable' USING ERRCODE = 'P2001';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtextextended(p_tenant::text, 485631));
    PERFORM u.id FROM commerce.global_user u
    WHERE u.id IN (actor, p_target) OR EXISTS (
        SELECT 1 FROM commerce.tenant_membership m
        WHERE m.tenant_id = p_tenant AND m.user_id = u.id AND m.role = 'ADMIN' AND m.status = 'ACTIVE'
    )
    ORDER BY u.id
    FOR SHARE OF u;

    SELECT m.role INTO actor_role
    FROM commerce.tenant_membership m JOIN commerce.global_user u ON u.id = m.user_id
    WHERE m.tenant_id = p_tenant AND m.user_id = actor AND m.status = 'ACTIVE' AND u.status = 'ACTIVE';
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Tenant unavailable' USING ERRCODE = 'P2001';
    ELSIF actor_role <> 'ADMIN' THEN
        RAISE EXCEPTION 'Tenant access denied' USING ERRCODE = 'P2002';
    END IF;

    SELECT m.role, m.status INTO existing_role, existing_status FROM commerce.tenant_membership m
    WHERE m.tenant_id = p_tenant AND m.user_id = p_target;

    IF p_revoke THEN
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Membership unavailable' USING ERRCODE = 'P2001';
        ELSIF existing_status = 'REVOKED' THEN
            RETURN;
        END IF;
        next_role := existing_role;
        next_status := 'REVOKED';
    ELSE
        IF p_role IS NULL OR p_role NOT IN ('ADMIN', 'MEMBER') THEN
            RAISE EXCEPTION 'Invalid membership role' USING ERRCODE = '22023';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM commerce.global_user u WHERE u.id = p_target AND u.status = 'ACTIVE') THEN
            RAISE EXCEPTION 'Target is not eligible' USING ERRCODE = 'P2004';
        END IF;
        next_role := p_role;
        next_status := 'ACTIVE';
        IF existing_role = next_role AND existing_status = next_status THEN
            RETURN;
        END IF;
    END IF;

    IF existing_status = 'ACTIVE' AND existing_role = 'ADMIN'
       AND (next_status <> 'ACTIVE' OR next_role <> 'ADMIN')
       AND NOT EXISTS (
           SELECT 1 FROM commerce.tenant_membership m JOIN commerce.global_user u ON u.id = m.user_id
           WHERE m.tenant_id = p_tenant AND m.user_id <> p_target
             AND m.role = 'ADMIN' AND m.status = 'ACTIVE' AND u.status = 'ACTIVE'
       ) THEN
        RAISE EXCEPTION 'Last administrator' USING ERRCODE = 'P2003';
    END IF;

    INSERT INTO commerce.tenant_membership (tenant_id, user_id, role, status)
    VALUES (p_tenant, p_target, next_role, next_status)
    ON CONFLICT (tenant_id, user_id) DO UPDATE
    SET role = excluded.role, status = excluded.status, updated_at = CURRENT_TIMESTAMP;
    INSERT INTO commerce.tenant_access_audit (
        tenant_id, actor_user_id, target_user_id, action, previous_role, previous_status, resulting_role, resulting_status
    ) VALUES (
        p_tenant, actor, p_target, CASE WHEN p_revoke THEN 'MEMBERSHIP_REVOKED' ELSE 'MEMBERSHIP_ASSIGNED' END,
        existing_role, existing_status, next_role, next_status
    );
END;
$$;

CREATE FUNCTION commerce.assign_membership(p_tenant uuid, p_target uuid, p_role text) RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$ SELECT commerce.change_membership(p_tenant, p_target, p_role, false) $$;

CREATE FUNCTION commerce.revoke_membership(p_tenant uuid, p_target uuid) RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$ SELECT commerce.change_membership(p_tenant, p_target, NULL, true) $$;

CREATE FUNCTION commerce.audit_store_write() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    INSERT INTO commerce.tenant_access_audit (tenant_id, actor_user_id, store_id, action)
    VALUES (NEW.tenant_id, commerce.context_uuid('commerce.actor_id'), NEW.id,
        CASE TG_OP WHEN 'INSERT' THEN 'STORE_CREATED' ELSE 'STORE_UPDATED' END);
    RETURN NEW;
END;
$$;

CREATE TRIGGER audit_store_write AFTER INSERT OR UPDATE ON commerce.store
FOR EACH ROW EXECUTE FUNCTION commerce.audit_store_write();
REVOKE ALL ON FUNCTION commerce.audit_store_write() FROM PUBLIC;

REVOKE ALL ON FUNCTION commerce.list_my_tenants(uuid, integer), commerce.resolve_tenant(uuid),
    commerce.lock_tenant(uuid), commerce.provision_tenant(text, uuid), commerce.change_membership(uuid, uuid, text, boolean),
    commerce.assign_membership(uuid, uuid, text), commerce.revoke_membership(uuid, uuid) FROM PUBLIC;


GRANT EXECUTE ON FUNCTION commerce.list_my_tenants(uuid, integer), commerce.resolve_tenant(uuid),
    commerce.lock_tenant(uuid), commerce.assign_membership(uuid, uuid, text), commerce.revoke_membership(uuid, uuid)
    TO commerce_app;
GRANT EXECUTE ON FUNCTION commerce.provision_tenant(text, uuid) TO commerce_operator;

-- The migration login can assign ownership to the NOLOGIN execution roles.
-- Their temporary CREATE privilege is removed before the migration commits.
GRANT CREATE ON SCHEMA commerce TO commerce_tenant_discovery, commerce_tenant_mutator;
ALTER FUNCTION commerce.list_my_tenants(uuid, integer) OWNER TO commerce_tenant_discovery;
ALTER FUNCTION commerce.resolve_tenant(uuid) OWNER TO commerce_tenant_discovery;
ALTER FUNCTION commerce.lock_tenant(uuid) OWNER TO commerce_tenant_mutator;
ALTER FUNCTION commerce.provision_tenant(text, uuid) OWNER TO commerce_tenant_mutator;
ALTER FUNCTION commerce.change_membership(uuid, uuid, text, boolean) OWNER TO commerce_tenant_mutator;
ALTER FUNCTION commerce.assign_membership(uuid, uuid, text) OWNER TO commerce_tenant_mutator;
ALTER FUNCTION commerce.revoke_membership(uuid, uuid) OWNER TO commerce_tenant_mutator;
ALTER FUNCTION commerce.audit_store_write() OWNER TO commerce_tenant_mutator;
REVOKE CREATE ON SCHEMA commerce FROM commerce_tenant_discovery, commerce_tenant_mutator;
