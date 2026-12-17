// PostgreSQL embutido, somente para desenvolvimento e testes.
import fs from 'node:fs';
import EmbeddedPostgres from 'embedded-postgres';
import pg from 'pg';

/** Confere se o banco desta pasta já está no ar (a janela anterior pode ter sido fechada à força). */
async function running(url, dir) {
  const client = new pg.Client({ connectionString: url, connectionTimeoutMillis: 2000 });
  try {
    await client.connect();
    const { rows } = await client.query('SHOW data_directory');
    return fs.realpathSync(rows[0].data_directory) === fs.realpathSync(dir);
  } catch { return false; } finally { await client.end().catch(() => {}); }
}

export async function startLocalDb(dir, port, database) {
  const url = `postgres://postgres:local@127.0.0.1:${port}/${database}`;
  process.env.DATABASE_URL = url;
  const isNew = !fs.existsSync(`${dir}/PG_VERSION`);
  if (!isNew && await running(url, dir)) return { stop: async () => {} };
  const server = new EmbeddedPostgres({
    databaseDir: dir, user: 'postgres', password: 'local', port, persistent: true,
    initdbFlags: ['--encoding=UTF8', '--locale=C'], onLog: () => {}, onError: (e) => e && console.error(String(e)),
  });
  if (isNew) await server.initialise();
  await server.start();
  if (isNew) await server.createDatabase(database);
  return server;
}
