-- Run via psql in the product database as its bootstrap administrator, before Flyway.
\getenv runtime_password COMMERCE_APP_PASSWORD
\getenv migration_password COMMERCE_MIGRATOR_PASSWORD
\getenv operator_password COMMERCE_OPERATOR_PASSWORD

BEGIN;

SELECT length(:'runtime_password') > 0 AND length(:'migration_password') > 0
    AND length(:'operator_password') > 0
    AND btrim(:'runtime_password') <> '' AND btrim(:'migration_password') <> ''
    AND btrim(:'operator_password') <> ''
    AND :'runtime_password' <> :'migration_password'
    AND :'runtime_password' <> :'operator_password'
    AND :'migration_password' <> :'operator_password' AS distinct_passwords
\gset
\if :distinct_passwords
\else
DO $$ BEGIN RAISE EXCEPTION 'Distinct nonblank database role passwords are required'; END $$;
\endif

SELECT format('CREATE ROLE %I', role_name)
FROM (VALUES ('commerce_app'), ('commerce_migrator'), ('commerce_operator'),
             ('commerce_tenant_discovery'), ('commerce_tenant_mutator'),
             ('commerce_operational_reader'), ('commerce_operational_writer'),
             ('commerce_operational_identity'), ('commerce_operational_membership'),
             ('commerce_cash_register_reader'), ('commerce_cash_register_writer'),
             ('commerce_pos_reader'), ('commerce_pos_writer'), ('commerce_pos_registry'),
             ('commerce_pos_session_guard'), ('commerce_pos_cash_guard')) AS required(role_name)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = required.role_name)
\gexec

ALTER ROLE commerce_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    PASSWORD :'runtime_password';
ALTER ROLE commerce_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    PASSWORD :'migration_password';
ALTER ROLE commerce_operator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
    PASSWORD :'operator_password';
ALTER ROLE commerce_tenant_discovery NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_tenant_mutator NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_operational_reader NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_operational_writer NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_operational_identity NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_operational_membership NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_cash_register_reader NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_cash_register_writer NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_pos_reader NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_pos_writer NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_pos_registry NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_pos_session_guard NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE commerce_pos_cash_guard NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_auth_members m JOIN pg_roles member ON member.oid = m.member
        JOIN pg_roles granted ON granted.oid = m.roleid
        WHERE member.rolname IN ('commerce_app', 'commerce_operator', 'commerce_tenant_discovery',
                                 'commerce_tenant_mutator', 'commerce_migrator', 'commerce_operational_reader',
                                 'commerce_operational_writer', 'commerce_operational_identity',
                                 'commerce_operational_membership', 'commerce_cash_register_reader',
                                 'commerce_cash_register_writer', 'commerce_pos_reader', 'commerce_pos_writer', 'commerce_pos_registry',
                                 'commerce_pos_session_guard', 'commerce_pos_cash_guard')
          AND NOT (member.rolname = 'commerce_migrator'
                   AND granted.rolname IN ('commerce_tenant_discovery', 'commerce_tenant_mutator',
                                          'commerce_operational_reader', 'commerce_operational_writer',
                                          'commerce_operational_identity', 'commerce_operational_membership',
                                          'commerce_cash_register_reader', 'commerce_cash_register_writer', 'commerce_pos_reader', 'commerce_pos_writer', 'commerce_pos_registry',
                                 'commerce_pos_session_guard', 'commerce_pos_cash_guard'))
    ) OR EXISTS (
        SELECT 1 FROM pg_auth_members m JOIN pg_roles member ON member.oid = m.member
        JOIN pg_roles granted ON granted.oid = m.roleid
        WHERE granted.rolname IN ('commerce_operational_reader', 'commerce_operational_writer',
                                  'commerce_operational_identity', 'commerce_operational_membership',
                                  'commerce_cash_register_reader', 'commerce_cash_register_writer', 'commerce_pos_reader', 'commerce_pos_writer', 'commerce_pos_registry',
                                 'commerce_pos_session_guard', 'commerce_pos_cash_guard')
          AND (member.rolname <> 'commerce_migrator' OR m.admin_option OR m.inherit_option OR NOT m.set_option)
    ) OR EXISTS (
        SELECT 1 FROM pg_shdepend d JOIN pg_roles r ON r.oid = d.refobjid
        WHERE d.refclassid = 'pg_catalog.pg_authid'::regclass AND d.deptype = 'o'
          AND r.rolname IN ('commerce_app', 'commerce_operator')
          AND d.dbid IN (0, (SELECT oid FROM pg_database WHERE datname = current_database()))
    ) THEN
        RAISE EXCEPTION 'Unexpected database role membership or ownership';
    END IF;
END;
$$;

GRANT commerce_tenant_discovery, commerce_tenant_mutator TO commerce_migrator WITH INHERIT FALSE;
GRANT commerce_tenant_discovery, commerce_tenant_mutator TO commerce_migrator WITH SET TRUE;
GRANT commerce_operational_reader, commerce_operational_writer, commerce_operational_identity,
    commerce_operational_membership TO commerce_migrator WITH ADMIN FALSE, INHERIT FALSE, SET TRUE;
GRANT commerce_cash_register_reader, commerce_cash_register_writer TO commerce_migrator
    WITH ADMIN FALSE, INHERIT FALSE, SET TRUE;
GRANT commerce_pos_reader, commerce_pos_writer, commerce_pos_registry, commerce_pos_session_guard,
    commerce_pos_cash_guard TO commerce_migrator WITH ADMIN FALSE, INHERIT FALSE, SET TRUE;
SELECT format('GRANT CREATE ON DATABASE %I TO commerce_migrator', current_database())
\gexec
SELECT format('REVOKE TEMPORARY ON DATABASE %I FROM PUBLIC', current_database())
\gexec
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO commerce_migrator;

-- Upgrade a V1–V3 installation by transferring only known product objects.
DO $$
DECLARE
    table_name text;
BEGIN
    IF to_regnamespace('commerce') IS NOT NULL THEN
        ALTER SCHEMA commerce OWNER TO commerce_migrator;
    END IF;
    IF to_regclass('public.flyway_schema_history') IS NOT NULL THEN
        ALTER TABLE public.flyway_schema_history OWNER TO commerce_migrator;
    END IF;
    FOREACH table_name IN ARRAY ARRAY['global_user', 'external_identity', 'identity_audit',
            'spring_session', 'spring_session_attributes', 'oidc_transaction'] LOOP
        IF to_regclass(format('commerce.%I', table_name)) IS NOT NULL THEN
            EXECUTE format('ALTER TABLE commerce.%I OWNER TO commerce_migrator', table_name);
        END IF;
    END LOOP;
    IF to_regprocedure('commerce.provision_global_user(text,text)') IS NOT NULL THEN
        ALTER FUNCTION commerce.provision_global_user(text, text) OWNER TO commerce_migrator;
    END IF;
    IF to_regprocedure('commerce.suspend_global_user(uuid)') IS NOT NULL THEN
        ALTER FUNCTION commerce.suspend_global_user(uuid) OWNER TO commerce_migrator;
    END IF;
END;
$$;

COMMIT;
