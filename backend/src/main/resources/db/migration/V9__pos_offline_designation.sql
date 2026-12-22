-- US-004.4 / TECHNICAL-02. Additive schema change; no historical DML.
ALTER TABLE commerce.pos_terminal
    ADD COLUMN offline_designated boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT pos_terminal_offline_eligible CHECK
        (NOT offline_designated OR (state = 'AUTHORIZED' AND cash_register_id IS NOT NULL));
CREATE UNIQUE INDEX pos_terminal_one_offline_per_store
    ON commerce.pos_terminal(tenant_id, store_id) WHERE offline_designated;

ALTER TABLE commerce.pos_audit_event
    ADD COLUMN previous_offline_designated boolean NOT NULL DEFAULT false,
    ADD COLUMN new_offline_designated boolean NOT NULL DEFAULT false,
    DROP CONSTRAINT pos_audit_event_action_check,
    ADD CONSTRAINT pos_audit_event_action_check CHECK
        (action IN ('ENROLLED', 'LINKED', 'RELINKED', 'AUTHORIZED', 'REVOKED', 'ROTATED',
            'OFFLINE_GRANTED', 'OFFLINE_WITHDRAWN'));

-- The V8 SELECT grants cover new columns; preserve restricted INSERT on
-- terminal (enrollment uses DEFAULT false) and append-only audit privileges.
GRANT UPDATE (offline_designated) ON commerce.pos_terminal TO commerce_pos_writer;
GRANT INSERT (previous_offline_designated, new_offline_designated)
    ON commerce.pos_audit_event TO commerce_pos_writer;

CREATE OR REPLACE FUNCTION commerce.pos_terminal_body(p_row commerce.pos_terminal) RETURNS jsonb
LANGUAGE sql STABLE STRICT SET search_path = pg_catalog, pg_temp
AS $$
    SELECT jsonb_build_object('id', p_row.id, 'installationId', p_row.installation_id,
        'name', p_row.name, 'state', p_row.state, 'cashRegisterId', p_row.cash_register_id,
        'keySha256', encode(p_row.key_sha256, 'hex'), 'credentialGeneration', p_row.credential_generation::text,
        'onlineConfigured', p_row.state = 'AUTHORIZED',
        'offlineDesignated', p_row.offline_designated,
        'createdAt', commerce.pos_time(p_row.created_at), 'updatedAt', commerce.pos_time(p_row.updated_at))
$$;

CREATE OR REPLACE FUNCTION commerce.pos_audit_record(p_actor uuid, p_previous commerce.pos_terminal,
    p_current commerce.pos_terminal, p_action text) RETURNS void
LANGUAGE sql VOLATILE SET search_path = pg_catalog, pg_temp
AS $$
    INSERT INTO commerce.pos_audit_event(tenant_id, store_id, terminal_id, actor_id, action, revision_after,
        lifecycle_generation, credential_generation, occurred_at, previous_state, new_state,
        previous_register_id, new_register_id, name, reason, previous_offline_designated, new_offline_designated)
    VALUES (p_current.tenant_id, p_current.store_id, p_current.id, p_actor, p_action, p_current.revision,
        p_current.lifecycle_generation, p_current.credential_generation, p_current.updated_at, p_previous.state,
        p_current.state, p_previous.cash_register_id, p_current.cash_register_id, p_current.name, p_current.revoke_reason,
        coalesce(p_previous.offline_designated, false), p_current.offline_designated)
$$;

CREATE OR REPLACE FUNCTION commerce.pos_change_terminal(p_actor uuid, p_action text, p_existing commerce.pos_terminal,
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
    next_offline boolean := p_existing.offline_designated;
    occupied boolean;
    violated_constraint text;
    event_action text;
BEGIN
    IF p_action = 'REVOKE' AND p_existing.state = 'REVOKED' AND p_reason = p_existing.revoke_reason THEN
        RETURN;
    END IF;
    -- Under the existing tenant mutex. A withdrawal precedes the REVOKED
    -- guard so an unoccupied store is an equivalent no-op for any visible target.
    IF p_action IN ('OFFLINE_GRANT', 'OFFLINE_WITHDRAW') THEN
        SELECT EXISTS (SELECT 1 FROM commerce.pos_terminal t
            WHERE t.tenant_id = p_existing.tenant_id AND t.store_id = p_existing.store_id
                AND t.id <> p_existing.id AND t.offline_designated) INTO occupied;
        IF occupied OR (p_action = 'OFFLINE_GRANT' AND
            (p_existing.state <> 'AUTHORIZED' OR NOT commerce.pos_active_register(p_existing.cash_register_id))) THEN
            RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
        END IF;
        IF p_existing.offline_designated = (p_action = 'OFFLINE_GRANT') THEN RETURN; END IF;
        next_offline := p_action = 'OFFLINE_GRANT';
        event_action := CASE WHEN next_offline THEN 'OFFLINE_GRANTED' ELSE 'OFFLINE_WITHDRAWN' END;
    ELSE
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
                IF (p_existing.offline_designated AND next_register IS DISTINCT FROM p_register)
                    OR NOT commerce.pos_active_register(p_register) THEN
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
                next_offline := false;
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
    END IF;
    BEGIN
        UPDATE commerce.pos_terminal SET state = next_state, cash_register_id = next_register,
            key_sha256 = next_hash, credential_generation = next_generation, revoke_reason = next_reason,
            offline_designated = next_offline, revision = revision + 1, updated_at = clock_timestamp()
        WHERE id = p_existing.id RETURNING * INTO STRICT changed_row;
    EXCEPTION WHEN unique_violation THEN
        GET STACKED DIAGNOSTICS violated_constraint = CONSTRAINT_NAME;
        IF violated_constraint = 'pos_terminal_one_offline_per_store' THEN
            RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
        END IF;
        RAISE;
    END;
    PERFORM commerce.pos_audit_record(p_actor, p_existing, changed_row, event_action);
END;
$$;

-- V8 owns these SECURITY DEFINER functions with separate internal roles.
-- CREATE OR REPLACE preserves existing owner, ACL and signature.
GRANT CREATE ON SCHEMA commerce TO commerce_pos_reader, commerce_pos_writer;
SET LOCAL ROLE commerce_pos_reader;
CREATE OR REPLACE FUNCTION commerce.pos_reader_page(p_tenant uuid, p_store uuid, p_mode text,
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
                    'newCashRegisterId', a.new_register_id, 'name', a.name, 'reason', a.reason,
                    'previousOfflineDesignated', CASE WHEN a.action = 'ENROLLED' THEN NULL
                        ELSE a.previous_offline_designated END,
                    'newOfflineDesignated', a.new_offline_designated) END AS body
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

RESET ROLE;
SET LOCAL ROLE commerce_pos_writer;
CREATE OR REPLACE FUNCTION commerce.pos_command(p_actor uuid, p_tenant uuid, p_store uuid, p_session text, p_absolute_ms bigint,
    p_session_binding text, p_operation text, p_input jsonb) RETURNS jsonb
LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    row_terminal commerce.pos_terminal;
    row_intent commerce.pos_enrollment_intent;
    row_challenge commerce.pos_challenge;
    terminal_id uuid;
    intent_id uuid;
    challenge_id uuid;
    register_id uuid;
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
    -- Validate the complete offline command before evaluating any proof/intent field.
    IF action IN ('OFFLINE_GRANT', 'OFFLINE_WITHDRAW') THEN
        IF p_operation IS NULL OR p_operation NOT IN ('PREPARE', 'APPLY')
            OR jsonb_typeof(p_input) IS DISTINCT FROM 'object'
            OR jsonb_typeof(p_input->'action') IS DISTINCT FROM 'string'
            OR jsonb_typeof(p_input->'terminalId') IS DISTINCT FROM 'string'
            OR p_input - 'action' - 'terminalId' <> '{}'::jsonb
            OR (p_input->>'terminalId') !~ '^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$'
        THEN
            RAISE EXCEPTION 'Invalid POS input' USING ERRCODE = 'P2080';
        END IF;
        terminal_id := (p_input->>'terminalId')::uuid;
    ELSE
        terminal_id := (p_input->>'terminalId')::uuid;
        intent_id := (p_input->>'intentId')::uuid;
        challenge_id := (p_input->>'challengeId')::uuid;
        register_id := (p_input->>'cashRegisterId')::uuid;
    END IF;
    PERFORM set_config('commerce.actor_id', coalesce(p_actor::text, ''), true);
    PERFORM set_config('commerce.tenant_id', coalesce(p_tenant::text, ''), true);
    PERFORM set_config('commerce.store_id', coalesce(p_store::text, ''), true);
    mode := CASE
        WHEN p_operation = 'ACCESS' THEN p_input->>'mode'
        WHEN p_operation = 'AUDIT' OR action IN ('OFFLINE_GRANT', 'OFFLINE_WITHDRAW') THEN 'ADMIN'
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

    IF action IN ('OFFLINE_GRANT', 'OFFLINE_WITHDRAW') THEN
        IF p_operation = 'PREPARE' THEN
            RETURN commerce.pos_snapshot(row_terminal, authority);
        END IF;
        PERFORM commerce.pos_change_terminal(p_actor, action, row_terminal, NULL, NULL, NULL);
        PERFORM commerce.pos_session_deadline(p_actor, p_session, p_absolute_ms, true);
        RETURN jsonb_build_object('status', 204);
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
        IF action = 'AUTHORIZE' AND row_terminal.offline_designated
            AND row_terminal.cash_register_id IS DISTINCT FROM register_id THEN
            RAISE EXCEPTION 'POS resource conflicts' USING ERRCODE = 'P2087';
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

RESET ROLE;
REVOKE CREATE ON SCHEMA commerce FROM commerce_pos_reader, commerce_pos_writer;
