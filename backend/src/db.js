import pg from 'pg';
import { config } from './config.js';

pg.types.setTypeParser(1082, (v) => v);          // date: mantém "AAAA-MM-DD"
pg.types.setTypeParser(20, Number);              // bigint
pg.types.setTypeParser(1700, Number);            // numeric

export const pool = new pg.Pool({
  connectionString: config.databaseUrl,
  ssl: config.databaseSsl ? { rejectUnauthorized: true } : undefined,
  max: 15,
});
pool.on('error', (err) => console.error('Erro no pool do PostgreSQL:', err.message));

const camel = (s) => s.replace(/_([a-z0-9])/g, (_, c) => c.toUpperCase());
const convert = (row) => Object.fromEntries(Object.entries(row).map(([k, v]) => [camel(k), v]));

/** Executa SQL parametrizado e devolve linhas com chaves em camelCase. */
export async function query(sql, params = [], client = pool) {
  return (await client.query(sql, params)).rows.map(convert);
}
export async function one(sql, params, client) {
  return (await query(sql, params, client))[0];
}
/** Executa fn em uma transação; desfaz tudo se houver erro. */
export async function tx(fn) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await fn(client);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    await client.query('ROLLBACK');
    throw err;
  } finally {
    client.release();
  }
}
