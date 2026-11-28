import { randomBytes } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { createServer } from 'node:net';
import { setTimeout as delay } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';

const cwd = fileURLToPath(new URL('../', import.meta.url));
const project = 'sf-commerce-saas-test-' + randomBytes(6).toString('hex');
const env = {
  ...process.env,
  COMPOSE_PROJECT_NAME: project,
  POSTGRES_PASSWORD: randomBytes(24).toString('hex'),
  SPRING_DATASOURCE_URL: 'jdbc:postgresql://127.0.0.1:15432/appdb',
  SPRING_DATASOURCE_USERNAME: 'appuser',
  SERVER_PORT: '8080',
  API_PROXY_TARGET: 'http://127.0.0.1:8080',
};
env.SPRING_DATASOURCE_PASSWORD = env.POSTGRES_PASSWORD;
const composeArgs = ['compose', '-f', 'infra/docker-compose.yml', '-p', project];
const options = { cwd, env };
let backend;
let frontend;
let startedCompose = false;

async function requireFreePort(port) {
  await new Promise((resolve, reject) => {
    const server = createServer();
    server.once('error', () => reject(new Error(`Loopback port ${port} must be free`)));
    server.listen(port, '127.0.0.1', () => server.close(resolve));
  });
}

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
  await Promise.all([15432, 8080, 5173].map(requireFreePort));
  console.log(`Isolated Compose project: ${project}`);
  startedCompose = true;
  run('docker', [...composeArgs, 'up', '-d', '--wait', '--wait-timeout', '90', 'postgres']);
  const backendArgs = ['-jar', 'backend/target/commerce-saas.jar'];
  const readiness = 'http://127.0.0.1:8080/api/health';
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
  frontend = start(process.execPath, ['node_modules/vite/bin/vite.js', '--strictPort'], frontendDir);
  await waitFor('http://127.0.0.1:5173/', frontend);
  const result = spawnSync(process.execPath, ['node_modules/@playwright/test/cli.js', 'test', 'bootstrap.spec.ts'], {
    ...options, cwd: frontendDir, stdio: 'inherit',
  });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error(`Playwright failed with exit ${result.status}`);
} finally {
  await Promise.all([stop(frontend), stop(backend)]);
  if (startedCompose) run('docker', [...composeArgs, 'down']);
}
