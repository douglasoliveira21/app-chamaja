// Sobe a API com um PostgreSQL local em .pgdata. Não use em produção.
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { startLocalDb } from './local-db.js';

if (process.env.NODE_ENV === 'production') throw new Error('npm run dev não pode ser usado em produção.');
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const pg = await startLocalDb(path.join(root, '.pgdata'), Number(process.env.DEV_DB_PORT || 54329), 'chamaja');
for (const s of ['SIGINT', 'SIGTERM']) process.once(s, async () => { await pg.stop(); });
await import('../src/server.js');
console.log(`Painel administrativo: http://localhost:${process.env.PORT || 3000}/admin/`);
