import { createServer } from 'node:net';

export function testPorts(env = process.env, { auth = true } = {}) {
  const defaults = {
    POSTGRES: '15432',
    BACKEND: '8080',
    FRONTEND: '5173',
    KEYCLOAK: '18443',
  };
  const active = Object.entries(defaults).filter(([service]) => auth || service !== 'KEYCLOAK');
  const ports = Object.fromEntries(active.map(([service, fallback]) => {
    const name = `COMMERCE_TEST_${service}_PORT`;
    const raw = env[name] ?? fallback;
    if (!raw || raw.length > 5 || /[^0-9]/.test(raw) || Number(raw) < 1 || Number(raw) > 65535) {
      throw new Error(`${name} must be a decimal port from 1 to 65535`);
    }
    return [service.toLowerCase(), Number(raw)];
  }));
  if (new Set(Object.values(ports)).size !== Object.keys(ports).length) {
    throw new Error('Commerce test ports must be distinct');
  }
  return auth ? ports : { ...ports, keycloak: Number(defaults.KEYCLOAK) };
}

export function assertFreePort(port) {
  return new Promise((resolve, reject) => {
    const server = createServer();
    server.once('error', (error) => reject(new Error(
      `Loopback port ${port} is unavailable (${error.code})`, { cause: error },
    )));
    server.listen(port, '127.0.0.1', () => server.close(resolve));
  });
}
