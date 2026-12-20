import { createHash, randomBytes, X509Certificate } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { chmodSync, copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { get } from 'node:https';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { isolatedDatabaseEnv, provisionDatabase } from './test-database.mjs';
import { assertFreePort, testPorts } from './test-ports.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
const frontend = join(root, 'frontend');
const local = process.argv.includes('--local');
const rollbackJar = process.env.COMMERCE_ROLLBACK_BASELINE_JAR;
if (local && rollbackJar) throw new Error('Rollback verification requires automated mode');
const ports = testPorts();
await Promise.all(Object.values(ports).map(assertFreePort));
const fixture = mkdtempSync(join(tmpdir(), 'commerce-auth-'));
const project = 'sf-commerce-saas-test-auth-' + randomBytes(6).toString('hex');
const cert = join(fixture, 'cert.pem');
const key = join(fixture, 'key.pem');
const trustStore = join(fixture, 'trust.p12');
const keycloakUrl = new URL(`https://localhost:${ports.keycloak}`);
const issuer = `${keycloakUrl.origin}/realms/commerce`;
const origin = new URL(`https://127.0.0.1:${ports.frontend}`).origin;
const backendOrigin = `http://127.0.0.1:${ports.backend}`;
const userSubject = '7d745884-f100-4ca1-8bfc-afc3fa9a0fcb';
const tenantUserSubject = '7d745884-f100-4ca1-8bfc-afc3fa9a0fcc';
const env = {
  ...process.env,
  COMPOSE_PROJECT_NAME: project,
  AUTH_FIXTURE_DIR: fixture,
  ...isolatedDatabaseEnv(ports.postgres),
  COMMERCE_TEST_FRONTEND_PORT: String(ports.frontend),
  COMMERCE_TEST_KEYCLOAK_PORT: String(ports.keycloak),
  COMMERCE_TEST_KEYCLOAK_PORT_SUFFIX: keycloakUrl.port ? `:${keycloakUrl.port}` : '',
  SERVER_ADDRESS: '127.0.0.1',
  SERVER_PORT: String(ports.backend),
  API_PROXY_TARGET: backendOrigin,
  OIDC_ISSUER_URI: issuer,
  OIDC_CLIENT_ID: 'commerce',
  OIDC_CLIENT_SECRET: randomBytes(24).toString('hex'),
  APP_EXTERNAL_ORIGIN: origin,
  APP_TLS_CERT: cert,
  APP_TLS_KEY: key,
  COMMERCE_POS_HMAC_KEY: randomBytes(32).toString('base64url'),
  COMMERCE_E2E_POS_ROLLBACK: rollbackJar ? '1' : '0',
  AUTH_E2E: '1',
  AUTH_E2E_USERNAME: 'commerce-test',
  AUTH_E2E_PASSWORD: randomBytes(16).toString('hex'),
  AUTH_E2E_UNKNOWN_USERNAME: 'commerce-unprovisioned',
  AUTH_E2E_UNKNOWN_PASSWORD: randomBytes(16).toString('hex'),
  TENANT_E2E_USERNAME: 'commerce-tenant-test',
  TENANT_E2E_PASSWORD: randomBytes(16).toString('hex'),
  NODE_EXTRA_CA_CERTS: cert,
};

const composeArgs = ['compose', '-f', 'infra/docker-compose.yml', '-p', project, '--profile', 'auth'];
const children = [];
let composeStarted = false;
const interrupted = new AbortController();
process.once('SIGINT', () => interrupted.abort());
process.once('SIGTERM', () => interrupted.abort());

function run(command, args, extra = {}) {
  const result = spawnSync(command, args, { cwd: root, env, stdio: 'inherit', ...extra });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`${command} exited with status ${result.status}`);
}

function start(command, args, cwd = root, overrides = {}) {
  const child = spawn(command, args, { cwd, env: { ...env, ...overrides }, stdio: 'inherit' });
  child.on('error', (error) => console.error(error.message));
  children.push(child);
  return child;
}

function stop(child) {
  if (!child.pid || child.exitCode !== null || child.signalCode !== null) return;
  return new Promise((resolve) => {
    child.once('exit', resolve);
    child.kill();
  });
}

function status(url, ca) {
  return new Promise((resolve, reject) => {
    const request = get(url, { ca, family: 4, signal: AbortSignal.timeout(1500) }, (response) => {
      response.resume();
      resolve(response.statusCode);
    });
    request.on('error', reject);
  });
}

async function waitFor(url, check, child) {
  for (let attempt = 0; attempt < 120; attempt++) {
    interrupted.signal.throwIfAborted();
    if (child && (!child.pid || child.exitCode !== null || child.signalCode !== null)) {
      throw new Error(`Process exited before ${url} was available`);
    }
    try {
      if (await check(url)) return;
    } catch {
      // Services may refuse connections during startup.
    }
    await delay(1000, undefined, { signal: interrupted.signal });
  }
  throw new Error(`Timed out waiting for ${url}`);
}

function prepareFixture() {
  const openssl = process.env.OPENSSL_BIN || (process.platform === 'win32'
    ? 'C:/Program Files/Git/usr/bin/openssl.exe'
    : 'openssl');
  run(openssl, ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2',
    '-subj', '/CN=localhost', '-addext', 'subjectAltName=DNS:localhost,IP:127.0.0.1',
    '-keyout', key, '-out', cert], { stdio: 'ignore' });
  chmodSync(key, 0o644); // Accessible to the isolated container through a read-only file bind.
  const certBytes = readFileSync(cert);
  const spki = new X509Certificate(certBytes).publicKey.export({ type: 'spki', format: 'der' });
  env.AUTH_E2E_CERT_SPKI = createHash('sha256').update(spki).digest('base64');
  const storePassword = randomBytes(16).toString('hex');
  env.AUTH_TRUSTSTORE_PASSWORD = storePassword;
  run('keytool', ['-importcert', '-noprompt', '-alias', 'commerce-local', '-file', cert,
    '-keystore', trustStore, '-storetype', 'PKCS12', '-storepass:env', 'AUTH_TRUSTSTORE_PASSWORD']);
  const realmDir = join(fixture, 'realm');
  mkdirSync(realmDir, { mode: 0o755 });
  const fixtureUser = (username, password, id) => ({
    id, username, enabled: true, firstName: 'Commerce', lastName: 'Test',
    email: `${username}@example.invalid`, emailVerified: true,
    credentials: [{ type: 'password', value: password, temporary: false }],
  });
  writeFileSync(join(realmDir, 'commerce-realm.json'), JSON.stringify({
    realm: 'commerce', enabled: true, registrationAllowed: false,
    clients: [{
      clientId: env.OIDC_CLIENT_ID, enabled: true, publicClient: false,
      secret: env.OIDC_CLIENT_SECRET, protocol: 'openid-connect', standardFlowEnabled: true,
      directAccessGrantsEnabled: false,
      redirectUris: [`${origin}/login/oauth2/code/commerce`],
      attributes: { 'pkce.code.challenge.method': 'S256' },
    }],
    users: [
      fixtureUser(env.AUTH_E2E_USERNAME, env.AUTH_E2E_PASSWORD, userSubject),
      fixtureUser(env.AUTH_E2E_UNKNOWN_USERNAME, env.AUTH_E2E_UNKNOWN_PASSWORD,
        '7d745884-f100-4ca1-8bfc-afc3fa9a0fdc'),
      fixtureUser(env.TENANT_E2E_USERNAME, env.TENANT_E2E_PASSWORD, tenantUserSubject),
    ],
  }), { mode: 0o644 });
  return certBytes;
}

function seedTenants() {
  function sql(user, password, input) {
    const result = spawnSync('docker', [...composeArgs, 'exec', '-T', '-e', 'PGPASSWORD', 'postgres',
      'psql', '-XqAt', '-v', 'ON_ERROR_STOP=1', '-h', '127.0.0.1', '-U', user, '-d', 'appdb',
      '-v', `issuer=${issuer}`, '-v', `subject=${userSubject}`, '-v', `tenant_subject=${tenantUserSubject}`], {
      cwd: root, env: { ...env, PGPASSWORD: password }, encoding: 'utf8', input,
      stdio: ['pipe', 'pipe', 'inherit'],
    });
    if (result.error) throw result.error;
    if (result.status !== 0) throw new Error('Tenant test fixture failed');
    return result.stdout.trim().split(/\r?\n/);
  }
  const [actor, tenantA, other, tenantB, tenantC] = sql('commerce_operator', env.COMMERCE_OPERATOR_PASSWORD, `
SELECT commerce.provision_global_user(:'issuer', :'subject') AS actor \\gset
SELECT :'actor';
SELECT commerce.provision_tenant('Empresa Norte', :'actor'::uuid);
SELECT commerce.provision_global_user(:'issuer', :'tenant_subject') AS other \\gset
SELECT :'other';
SELECT commerce.provision_tenant('Empresa Sur', :'other'::uuid);
SELECT commerce.provision_tenant('Empresa Reservada', :'other'::uuid);
`);
  if (![actor, tenantA, other, tenantB, tenantC].every((id) => /^[a-f0-9-]{36}$/.test(id))) {
    throw new Error('Unexpected tenant fixture identifiers');
  }
  const storeB = sql('commerce_app', env.COMMERCE_APP_PASSWORD, `
BEGIN;
SELECT set_config('commerce.actor_id', '${other}', true);
SELECT set_config('commerce.tenant_id', '${tenantB}', true);
SELECT commerce.assign_membership('${tenantB}', '${actor}', 'MEMBER');
INSERT INTO commerce.store(tenant_id, id, code, name)
VALUES ('${tenantB}', gen_random_uuid(), 'SUR', 'Sucursal Sur') RETURNING id;
COMMIT;
`).filter(Boolean).at(-1);
  if (!storeB || !/^[a-f0-9-]{36}$/.test(storeB)) throw new Error('Unexpected store fixture identifier');
  Object.assign(env, {
    TENANT_E2E_A: tenantA, TENANT_E2E_B: tenantB, TENANT_E2E_C: tenantC,
    TENANT_E2E_OTHER: other, TENANT_E2E_STORE_B: storeB,
  });
}

function rollbackSnapshot() {
  const result = spawnSync('docker', [...composeArgs, 'exec', '-T', 'postgres', 'psql',
    '-XqAt', '-v', 'ON_ERROR_STOP=1', '-U', 'appuser', '-d', 'appdb', '-c',
    `SELECT (SELECT count(*) FROM commerce.store_cash_register) || '/' ||
      (SELECT count(*) FROM commerce.store_cash_register_audit) || '/' ||
      (SELECT max(version) FROM public.flyway_schema_history WHERE success) || '/' ||
      (SELECT encode(sha256(convert_to(string_agg(to_jsonb(r)::text, '' ORDER BY r.id), 'UTF8')), 'hex')
         FROM commerce.store_cash_register r) || '/' ||
      (SELECT encode(sha256(convert_to(string_agg(to_jsonb(a)::text, '' ORDER BY a.id), 'UTF8')), 'hex')
         FROM commerce.store_cash_register_audit a) || '/' ||
      (SELECT count(*) FROM commerce.pos_terminal WHERE state = 'AUTHORIZED') || '/' ||
      (SELECT encode(sha256(convert_to(string_agg(to_jsonb(t)::text, '' ORDER BY t.id), 'UTF8')), 'hex')
         FROM commerce.pos_terminal t) || '/' ||
      (SELECT encode(sha256(convert_to(string_agg(to_jsonb(a)::text, '' ORDER BY a.id), 'UTF8')), 'hex')
         FROM commerce.pos_audit_event a) || '/' ||
      (SELECT encode(sha256(convert_to(string_agg(to_jsonb(i)::text, '' ORDER BY i.id), 'UTF8')), 'hex')
         FROM commerce.pos_installation i);`,
  ], { cwd: root, env, encoding: 'utf8' });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error('Could not verify V8 rollback fixture');
  return result.stdout.trim();
}

async function runBrowser(specs, report) {
  const browser = start(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', ...specs],
    frontend, report ? { PLAYWRIGHT_JUNIT_OUTPUT_FILE: report, COMMERCE_E2E_ROLLBACK: '1' } : {});
  const code = await new Promise((resolve, reject) => {
    browser.once('error', reject);
    browser.once('exit', resolve);
    interrupted.signal.addEventListener('abort', () => browser.kill(), { once: true });
  });
  if (code !== 0) throw new Error(`Authentication Playwright exited with status ${code}`);
}

try {
  const jar = join(fixture, 'commerce-saas.jar');
  copyFileSync(join(root, 'backend/target/commerce-saas.jar'), jar);
  const ca = prepareFixture();
  console.log(`Isolated OIDC Compose project: ${project}`);
  composeStarted = true;
  run('docker', [...composeArgs, 'up', '-d', '--wait', '--wait-timeout', '120']);
  provisionDatabase(composeArgs, root, env);
  await waitFor(`${issuer}/.well-known/openid-configuration`, async (url) => await status(url, ca) === 200);
  const backendArgs = [
    `-Djavax.net.ssl.trustStore=${trustStore}`,
    `-Djavax.net.ssl.trustStorePassword=${env.AUTH_TRUSTSTORE_PASSWORD}`,
    '-jar',
  ];
  const healthy = async (url) => (await fetch(url, {
    signal: AbortSignal.timeout(1500),
  })).ok;
  const backend = start('java', [...backendArgs, jar]);
  await waitFor(`${backendOrigin}/api/health`, healthy, backend);
  seedTenants();
  const vite = start(process.execPath, [
    'node_modules/vite/bin/vite.js', '--port', String(ports.frontend), '--strictPort',
  ], frontend);
  await waitFor(origin, async (url) => await status(url, ca) === 200, vite);
  if (local) {
    console.log(`Open ${origin} after trusting ${cert} in your browser. Press Ctrl+C to stop.`);
    console.log(`Synthetic username: ${env.AUTH_E2E_USERNAME}. See the ephemeral realm fixture in ${fixture} for its password.`);
    await delay(2 ** 31 - 1, undefined, { signal: interrupted.signal });
  } else {
    const specs = ['auth.spec.ts', 'tenancy.spec.ts', 'cash-registers.spec.ts', 'pos-terminals.spec.ts'];
    if (rollbackJar) specs.push('pos-rollback.spec.ts');
    await runBrowser(specs);
    if (rollbackJar) {
      const before = rollbackSnapshot();
      if (!/^[1-9]\d*\/[1-9]\d*\/8\/(?:[0-9a-f]{64}\/){2}[1-9]\d*(?:\/[0-9a-f]{64}){3}$/.test(before)) {
        throw new Error('AG-06 requires V8, cash register data and an active POS installation');
      }
      await stop(backend);
      const previous = start('java', [...backendArgs, rollbackJar]);
      await waitFor(`${backendOrigin}/api/health`, healthy, previous);
      await runBrowser(['auth.spec.ts', 'pos-rollback.spec.ts'], join(frontend, 'test-results/e2e-rollback.xml'));
      if (rollbackSnapshot() !== before) throw new Error('AG-06 persisted cash register or POS data changed');
      console.log(`AG-06 PASS: previous binary healthy, OIDC and operational access passed, V8 registers/events/version ${before.split('/').slice(0, 3).join('/')}, row digests preserved`);
    }
  }
} catch (error) {
  if (!interrupted.signal.aborted || !local) throw error;
} finally {
  await Promise.all(children.map(stop));
  if (composeStarted) run('docker', [...composeArgs, 'down']);
  rmSync(fixture, { recursive: true, force: true });
}
