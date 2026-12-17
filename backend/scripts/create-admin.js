// Uso: npm run create-admin -- email@empresa.com "Nome"
// A senha é pedida no terminal. Em automações, use a variável ADMIN_PASSWORD.
import readline from 'node:readline/promises';
import { one, pool, query } from '../src/db.js';
import { migrate } from '../src/migrate.js';
import { hashPassword } from '../src/security.js';

const [email, name = 'Administrador'] = process.argv.slice(2);
if (!email?.includes('@')) {
  console.error('Uso: npm run create-admin -- email@empresa.com "Nome"');
  process.exit(1);
}
let password = process.env.ADMIN_PASSWORD;
if (!password) {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
  password = await rl.question('Senha do administrador (mínimo de 10 caracteres): ');
  rl.close();
}
if (password.length < 10) { console.error('A senha precisa ter pelo menos 10 caracteres.'); process.exit(1); }
await migrate();
const existing = await one('SELECT role FROM users WHERE email = $1', [email.toLowerCase()]);
if (existing && existing.role !== 'admin') { console.error('Este e-mail já pertence a um cliente ou profissional.'); process.exit(1); }
await query(`INSERT INTO users (role, name, email, password_hash) VALUES ('admin',$1,$2,$3)
  ON CONFLICT (email) DO UPDATE SET password_hash = EXCLUDED.password_hash`, [name, email.toLowerCase(), await hashPassword(password)]);
console.log(`Administrador pronto: ${email}`);
await pool.end();
