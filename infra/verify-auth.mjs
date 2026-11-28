import { createHash, randomBytes, X509Certificate } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { chmodSync, copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { get } from 'node:https';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../', import.meta.url));
const frontend = join(root, 'frontend');
const local = process.argv.includes('--local');
const fixture = mkdtempSync(join(tmpdir(), 'commerce-auth-'));
const project = 'sf-commerce-saas-test-auth-' + randomBytes(6).toString('hex');
const cert = join(fixture, 'cert.pem');
const key = join(fixture, 'key.pem');
const trustStore = join(fixture, 'trust.p12');
const issuer = 'https://localhost:18443/realms/commerce';
const origin = 'https://127.0.0.1:5173';
const userSubject = '7d745884-f100-4ca1-8bfc-afc3fa9a0fcb';
const env = {
  ...process.env,
  COMPOSE_PROJECT_NAME: project,
  AUTH_FIXTURE_DIR: fixture,
  POSTGRES_PASSWORD: randomBytes(24).toString('hex'),
  SPRING_DATASOURCE_URL: 'jdbc:postgresql://127.0.0.1:15432/appdb',
  SPRING_DATASOURCE_USERNAME: 'appuser',
  SERVER_PORT: '8080',
  API_PROXY_TARGET: 'http://127.0.0.1:8080',
  OIDC_ISSUER_URI: issuer,
  OIDC_CLIENT_ID: 'commerce',
  OIDC_CLIENT_SECRET: randomBytes(24).toString('hex'),
  APP_EXTERNAL_ORIGIN: origin,
  APP_TLS_CERT: cert,
  APP_TLS_KEY: key,
  AUTH_E2E: '1',
  AUTH_E2E_USERNAME: 'commerce-test',
  AUTH_E2E_PASSWORD: randomBytes(16).toString('hex'),
  AUTH_E2E_UNKNOWN_USERNAME: 'commerce-unprovisioned',
  AUTH_E2E_UNKNOWN_PASSWORD: randomBytes(16).toString('hex'),
  NODE_EXTRA_CA_CERTS: cert,
};
env.SPRING_DATASOURCE_PASSWORD = env.POSTGRES_PASSWORD;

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

function start(command, args, cwd = root) {
  const child = spawn(command, args, { cwd, env, stdio: 'inherit' });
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

function assertFreePort(port) {
  return new Promise((resolve, reject) => {
    const server = createServer();
    server.once('error', () => reject(new Error(`Loopback port ${port} must be free`)));
    server.listen(port, '127.0.0.1', () => server.close(resolve));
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
    ],
  }), { mode: 0o644 });
  return certBytes;
}

try {
  await Promise.all([15432, 8080, 5173, 18443].map(assertFreePort));
  const jar = join(fixture, 'commerce-saas.jar');
  copyFileSync(join(root, 'backend/target/commerce-saas.jar'), jar);
  const ca = prepareFixture();
  console.log(`Isolated OIDC Compose project: ${project}`);
  composeStarted = true;
  run('docker', [...composeArgs, 'up', '-d', '--wait', '--wait-timeout', '120']);
  await waitFor(`${issuer}/.well-known/openid-configuration`, async (url) => await status(url, ca) === 200);
  const backend = start('java', [
    `-Djavax.net.ssl.trustStore=${trustStore}`,
    `-Djavax.net.ssl.trustStorePassword=${env.AUTH_TRUSTSTORE_PASSWORD}`,
    '-jar', jar,
  ]);
  await waitFor('http://127.0.0.1:8080/api/health', async (url) => (await fetch(url, {
    signal: AbortSignal.timeout(1500),
  })).ok, backend);
  run('docker', [...composeArgs, 'exec', '-T', 'postgres', 'psql', '-XAt', '-v', 'ON_ERROR_STOP=1',
    '-U', 'appuser', '-d', 'appdb', '-v', `issuer=${issuer}`, '-v', `subject=${userSubject}`],
  { input: "SELECT commerce.provision_global_user(:'issuer', :'subject');\n", stdio: ['pipe', 'inherit', 'inherit'] });
  const vite = start(process.execPath, ['node_modules/vite/bin/vite.js', '--strictPort'], frontend);
  await waitFor(origin, async (url) => await status(url, ca) === 200, vite);
  if (local) {
    console.log(`Open ${origin} after trusting ${cert} in your browser. Press Ctrl+C to stop.`);
    console.log(`Synthetic username: ${env.AUTH_E2E_USERNAME}. See the ephemeral realm fixture in ${fixture} for its password.`);
    await delay(2 ** 31 - 1, undefined, { signal: interrupted.signal });
  } else {
    const browser = start(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', 'auth.spec.ts'], frontend);
    const code = await new Promise((resolve, reject) => {
      browser.once('error', reject);
      browser.once('exit', resolve);
      interrupted.signal.addEventListener('abort', () => browser.kill(), { once: true });
    });
    if (code !== 0) throw new Error(`Authentication Playwright exited with status ${code}`);
  }
} catch (error) {
  if (!interrupted.signal.aborted || !local) throw error;
} finally {
  await Promise.all(children.map(stop));
  if (composeStarted) run('docker', [...composeArgs, 'down']);
  rmSync(fixture, { recursive: true, force: true });
}
