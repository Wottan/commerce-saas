import { randomBytes } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { isolatedDatabaseEnv, provisionDatabase } from './test-database.mjs';
import { assertFreePort, testPorts } from './test-ports.mjs';

const cwd = fileURLToPath(new URL('../', import.meta.url));
const project = 'sf-commerce-saas-test-' + randomBytes(6).toString('hex');
const ports = testPorts(process.env, { auth: false });
const backendOrigin = `http://127.0.0.1:${ports.backend}`;
const frontendOrigin = `http://127.0.0.1:${ports.frontend}`;
const env = {
  ...process.env,
  COMPOSE_PROJECT_NAME: project,
  ...isolatedDatabaseEnv(ports.postgres),
  COMMERCE_TEST_FRONTEND_PORT: String(ports.frontend),
  COMMERCE_TEST_KEYCLOAK_PORT: String(ports.keycloak),
  COMMERCE_TEST_KEYCLOAK_PORT_SUFFIX: `:${ports.keycloak}`,
  SERVER_ADDRESS: '127.0.0.1',
  SERVER_PORT: String(ports.backend),
  API_PROXY_TARGET: backendOrigin,
  AUTH_E2E: '0',
};
const composeArgs = ['compose', '-f', 'infra/docker-compose.yml', '-p', project];
const options = { cwd, env };
let backend;
let frontend;
let startedCompose = false;

function run(command, args, capture = false) {
  const result = spawnSync(command, args, {
    ...options,
    encoding: 'utf8',
    stdio: capture ? ['ignore', 'pipe', 'inherit'] : 'inherit',
  });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`${command} failed with exit ${result.status}`);
  return result.stdout?.trim();
}

function sql(query) {
  return run('docker', [
    ...composeArgs, 'exec', '-T', 'postgres', 'psql', '-XAt', '-v', 'ON_ERROR_STOP=1',
    '-U', 'appuser', '-d', 'appdb', '-c', query,
  ], true);
}

function migrationState() {
  const schema = sql("SELECT count(*) FROM information_schema.schemata WHERE schema_name = 'commerce'");
  const history = sql("SELECT installed_rank, checksum, success FROM public.flyway_schema_history WHERE version = '1'");
  if (schema !== '1' || !/^\d+\|-?\d+\|t$/.test(history)) {
    throw new Error('Expected commerce and exactly one successful V1 with a checksum');
  }
  return history;
}

async function stop(child) {
  if (!child || child.exitCode !== null || child.signalCode !== null || !child.pid) return;
  await new Promise((resolve) => {
    child.once('exit', resolve);
    child.kill();
  });
}

async function waitFor(url, child) {
  for (let attempt = 0; attempt < 60; attempt++) {
    if (child.exitCode !== null || child.signalCode !== null) {
      throw new Error(`Application exited before ${url} became ready`);
    }
    try {
      if ((await fetch(url, { signal: AbortSignal.timeout(1000) })).ok) return;
    } catch {
      // The application can refuse connections while starting.
    }
    await delay(1000);
  }
  throw new Error(`Timed out waiting for ${url}`);
}

function start(command, args, workingDirectory = cwd) {
  const child = spawn(command, args, { ...options, cwd: workingDirectory, stdio: 'inherit' });
  child.on('error', (error) => {
    console.error(error);
    process.exitCode = 1;
  });
  return child;
}

try {
  await Promise.all([ports.postgres, ports.backend, ports.frontend].map(assertFreePort));
  console.log(`Isolated Compose project: ${project}`);
  startedCompose = true;
  run('docker', [...composeArgs, 'up', '-d', '--wait', '--wait-timeout', '90', 'postgres']);
  provisionDatabase(composeArgs, cwd, env);
  const backendArgs = ['-jar', 'backend/target/commerce-saas.jar'];
  const readiness = `${backendOrigin}/api/health`;
  backend = start('java', backendArgs);
  await waitFor(readiness, backend);
  const first = migrationState();
  console.log(`CA-03 first boot V1 rank|checksum|success: ${first}`);
  await stop(backend);
  backend = start('java', backendArgs);
  await waitFor(readiness, backend);
  const second = migrationState();
  if (first !== second) throw new Error('Flyway V1 changed after the second boot');
  console.log(`CA-03 second boot V1 rank|checksum|success: ${second}`);
  const frontendDir = fileURLToPath(new URL('../frontend/', import.meta.url));
  frontend = start(process.execPath, [
    'node_modules/vite/bin/vite.js', '--port', String(ports.frontend), '--strictPort',
  ], frontendDir);
  await waitFor(frontendOrigin, frontend);
  const result = spawnSync(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', 'bootstrap.spec.ts'], {
    ...options, cwd: frontendDir, stdio: 'inherit',
  });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`Playwright failed with exit ${result.status}`);
} finally {
  await Promise.all([stop(frontend), stop(backend)]);
  if (startedCompose) run('docker', [...composeArgs, 'down']);
}
