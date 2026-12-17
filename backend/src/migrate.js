import fs from 'node:fs/promises';
import path from 'node:path';
import { root } from './config.js';
import { pool } from './db.js';

/** Aplica, em ordem, os arquivos de db/migrations ainda não aplicados. */
export async function migrate() {
  const client = await pool.connect();
  try {
    await client.query('SELECT pg_advisory_lock(728101)');
    await client.query('CREATE TABLE IF NOT EXISTS schema_migrations (name text PRIMARY KEY, applied_at timestamptz DEFAULT now())');
    const done = new Set((await client.query('SELECT name FROM schema_migrations')).rows.map((r) => r.name));
    const dir = path.join(root, 'db', 'migrations');
    for (const name of (await fs.readdir(dir)).filter((f) => f.endsWith('.sql')).sort()) {
      if (done.has(name)) continue;
      await client.query('BEGIN');
      try {
        await client.query(await fs.readFile(path.join(dir, name), 'utf8'));
        await client.query('INSERT INTO schema_migrations (name) VALUES ($1)', [name]);
        await client.query('COMMIT');
      } catch (err) {
        await client.query('ROLLBACK');
        throw new Error(`Falha na migração ${name}: ${err.message}`);
      }
      console.log(`Migração aplicada: ${name}`);
    }
  } finally {
    await client.query('SELECT pg_advisory_unlock(728101)').catch(() => {});
    client.release();
  }
}
