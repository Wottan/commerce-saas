import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';

const rolePasswords = ['COMMERCE_APP_PASSWORD', 'COMMERCE_MIGRATOR_PASSWORD', 'COMMERCE_OPERATOR_PASSWORD'];

export function isolatedDatabaseEnv() {
  const passwords = Object.fromEntries(rolePasswords.map((name) => [name, randomBytes(24).toString('hex')]));
  return {
    ...passwords,
    POSTGRES_PASSWORD: randomBytes(24).toString('hex'),
    SPRING_DATASOURCE_URL: 'jdbc:postgresql://127.0.0.1:15432/appdb',
    SPRING_DATASOURCE_USERNAME: 'commerce_app',
    SPRING_DATASOURCE_PASSWORD: passwords.COMMERCE_APP_PASSWORD,
    SPRING_FLYWAY_URL: 'jdbc:postgresql://127.0.0.1:15432/appdb',
    SPRING_FLYWAY_USER: 'commerce_migrator',
    SPRING_FLYWAY_PASSWORD: passwords.COMMERCE_MIGRATOR_PASSWORD,
  };
}

export function provisionDatabase(composeArgs, cwd, env) {
  const input = readFileSync(new URL('./provision-db-roles.sql', import.meta.url));
  const result = spawnSync('docker', [
    ...composeArgs, 'exec', '-T', ...rolePasswords.flatMap((name) => ['-e', name]),
    'postgres', 'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', 'appuser', '-d', 'appdb', '-f', '-',
  ], { cwd, env, input, stdio: ['pipe', 'inherit', 'inherit'] });
  if (result.error) throw result.error;
  if (result.status !== 0) throw new Error('Database role provisioning failed');
}
