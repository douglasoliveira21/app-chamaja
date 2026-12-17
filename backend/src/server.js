import { buildApp } from './app.js';
import { config } from './config.js';
import { pool, query } from './db.js';
import { cleanOrphans } from './files.js';
import { migrate } from './migrate.js';

if (!config.databaseUrl) {
  console.error('Defina DATABASE_URL no arquivo .env.');
  process.exit(1);
}
// O banco pode demorar alguns segundos a mais que a API para subir.
for (let attempt = 1; ; attempt++) {
  try { await query('SELECT 1'); break; } catch (err) {
    if (attempt === 15) throw err;
    console.log(`Aguardando o banco de dados (${err.code || err.message})...`);
    await new Promise((r) => setTimeout(r, 2000));
  }
}
await migrate();
const app = await buildApp();
await app.listen({ port: config.port, host: config.host });

async function housekeeping() {
  try {
    await query('DELETE FROM sessions WHERE refresh_expires < now()');
    await query('DELETE FROM password_resets WHERE expires_at < now()');
    await cleanOrphans();
  } catch (err) { app.log.error(err); }
}
housekeeping();
setInterval(housekeeping, 6 * 3600e3).unref();

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.once(signal, async () => { await app.close(); await pool.end(); process.exit(0); });
}
