import { after, before, test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';

const dir = await fs.mkdtemp(path.join(os.tmpdir(), 'chamaja-test-'));
process.env.NODE_ENV = 'test';
process.env.UPLOAD_DIR = path.join(dir, 'uploads');
let pg, app, db;
const logs = [];

before(async () => {
  if (!process.env.TEST_DATABASE_URL) {
    const { startLocalDb } = await import('../scripts/local-db.js');
    pg = await startLocalDb(path.join(dir, 'db'), 54391, 'chamaja_test');
  } else process.env.DATABASE_URL = process.env.TEST_DATABASE_URL;
  db = await import('../src/db.js');
  await (await import('../src/migrate.js')).migrate();
  app = await (await import('../src/app.js')).buildApp({ logger: false });
  const { hashPassword } = await import('../src/security.js');
  await db.query(`INSERT INTO users (role, name, email, password_hash) VALUES ('admin','Admin','admin@teste.com',$1)`, [await hashPassword('admin-senha-1')]);
});
after(async () => { await app?.close(); await db?.pool.end(); await pg?.stop(); await fs.rm(dir, { recursive: true, force: true }).catch(() => {}); });

async function call(method, url, { token, body, status = 200 } = {}) {
  const res = await app.inject({ method, url, headers: token ? { authorization: `Bearer ${token}` } : {}, payload: body });
  assert.equal(res.statusCode, status, `${method} ${url}: ${res.body.slice(0, 300)}`);
  return res.body && res.headers['content-type']?.includes('json') ? res.json() : res;
}
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64');
async function upload(token, kind, data = png, status = 201) {
  const b = 'xxBOUNDARYxx';
  const payload = Buffer.concat([Buffer.from(`--${b}\r\nContent-Disposition: form-data; name="file"; filename="a.png"\r\nContent-Type: image/png\r\n\r\n`), data, Buffer.from(`\r\n--${b}--\r\n`)]);
  const res = await app.inject({ method: 'POST', url: `/files?kind=${kind}`, payload, headers: { 'content-type': `multipart/form-data; boundary=${b}`, authorization: `Bearer ${token}` } });
  assert.equal(res.statusCode, status, res.body);
  return res.json();
}
const client = (n) => ({ name: `Cliente ${n} Souza`, email: `cliente${n}@teste.com`, phone: '(11) 98888-7777', password: 'senha1234', acceptTerms: true });
const pro = (n, document, extra) => ({ ...client(n), name: `José Pintor ${n}`, email: `pro${n}@teste.com`, document, address: 'Rua A, 100', city: 'São Paulo', state: 'sp',
  lat: -23.5505, lng: -46.6333, description: 'Serviços elétricos em geral', categoryIds: [2], services: [{ name: 'Instalação de luminária', priceCents: 12000 }], ...extra });

let c1, c2, p1, p2, adm, req1;

test('cadastro valida dados e cria sessões', async () => {
  c1 = await call('POST', '/v1/auth/register', { body: client(1), status: 201 });
  c2 = await call('POST', '/v1/auth/register', { body: client(2), status: 201 });
  assert.equal(c1.user.phone, '11988887777');
  assert.equal(c1.user.passwordHash, undefined);
  await call('POST', '/v1/auth/register', { body: client(1), status: 409 });
  await call('POST', '/v1/auth/register', { body: { ...client(3), password: 'curta' }, status: 400 });
  await call('POST', '/v1/auth/register', { body: { ...client(3), acceptTerms: false }, status: 400 });
  const bad = await call('POST', '/v1/auth/register/professional', { body: pro(9, '111.111.111-11'), status: 400 });
  assert.equal(bad.message, 'CPF ou CNPJ inválido.');
  p1 = await call('POST', '/v1/auth/register/professional', { body: pro(1, '529.982.247-25'), status: 201 });
  p2 = await call('POST', '/v1/auth/register/professional', { body: pro(2, '11.222.333/0001-81', { lat: -23.65, categoryIds: [2, 3], services: [] }), status: 201 });
  await call('POST', '/v1/auth/register/professional', { body: pro(3, '52998224725'), status: 409 });
  adm = await call('POST', '/v1/auth/login', { body: { email: 'admin@teste.com', password: 'admin-senha-1' } });
  await call('POST', '/v1/auth/login', { body: { email: 'cliente1@teste.com', password: 'errada' }, status: 401 });
  await call('POST', '/v1/auth/login', { body: { email: 'ninguem@teste.com', password: 'errada' }, status: 401 });
});

test('renovação de token troca os dois tokens', async () => {
  const s = await call('POST', '/v1/auth/login', { body: { email: 'cliente1@teste.com', password: 'senha1234' } });
  const n = await call('POST', '/v1/auth/refresh', { body: { refreshToken: s.refreshToken } });
  await call('GET', '/v1/me', { token: s.accessToken, status: 401 });
  await call('GET', '/v1/me', { token: n.accessToken });
  await call('POST', '/v1/auth/refresh', { body: { refreshToken: s.refreshToken }, status: 401 });
  await call('POST', '/v1/auth/logout', { token: n.accessToken, status: 204 });
  await call('GET', '/v1/me', { token: n.accessToken, status: 401 });
});

test('controle de acesso por perfil', async () => {
  await call('GET', '/v1/professionals', { status: 401 });
  for (const u of ['stats', 'users?role=client', 'reports', 'audit', 'requests', 'reviews', 'categories']) {
    await call('GET', `/v1/admin/${u}`, { token: c1.accessToken, status: 403 });
    await call('GET', `/v1/admin/${u}`, { status: 401 });
  }
  await call('GET', '/v1/me/professional/dashboard', { token: c1.accessToken, status: 403 });
  await call('POST', '/v1/requests', { token: p1.accessToken, status: 403 });
});

test('profissional só aparece depois de aprovado', async () => {
  assert.equal((await call('GET', '/v1/professionals', { token: c1.accessToken })).items.length, 0);
  const pending = await call('GET', '/v1/admin/users?role=professional&approval=pending', { token: adm.accessToken });
  assert.equal(pending.items.length, 2);
  for (const p of pending.items) await call('POST', `/v1/admin/professionals/${p.id}/approval`, { token: adm.accessToken, body: { approval: 'approved' }, status: 204 });
  await call('POST', `/v1/admin/professionals/${p1.user.id}/verified`, { token: adm.accessToken, body: { verified: true }, status: 204 });
});

test('busca, filtros e ordenação', async () => {
  const t = { token: c1.accessToken }, at = 'lat=-23.5536&lng=-46.6333';
  const all = await call('GET', `/v1/professionals?${at}`, t);
  assert.deepEqual(all.items.map((x) => x.id), [p1.user.id, p2.user.id]);
  assert.ok(Math.abs(all.items[0].distanceKm - 0.35) < 0.1, String(all.items[0].distanceKm));
  assert.equal(all.items[0].minPriceCents, 12000);
  assert.ok([-23.55, -23.551].includes(all.items[0].lat), "posição arredondada");
  const n = async (qs) => (await call('GET', `/v1/professionals?${qs}`, t)).items.length;
  assert.equal(await n('q=ELETRICISTA'), 2);
  assert.equal(await n('q=jose%20luminaria'), 1);
  assert.equal(await n('q=100%25'), 0);
  assert.equal(await n('categoryId=3'), 1);
  assert.equal(await n(`${at}&radiusKm=5`), 1);
  assert.equal(await n('maxPriceCents=11999'), 0);
  assert.equal(await n('maxPriceCents=12000&available=true'), 1);
  assert.equal(await n('minRating=4'), 0);
  for (const s of ['rating', 'price', 'reviews']) assert.equal(await n(`sort=${s}`), 2);
  const d = await call('GET', `/v1/professionals/${p1.user.id}?${at}`, t);
  assert.equal(d.verified, true);
  assert.equal(d.services.length, 1);
  assert.equal(d.document, undefined);
  assert.equal(d.address, undefined);
  assert.equal((await call('GET', '/v1/me/professional/dashboard', { token: p1.accessToken })).profileViews, 1);
});

test('fotos: validação e privacidade', async () => {
  await upload(c1.accessToken, 'request', Buffer.from('<script>alert(1)</script>'), 400);
  const f = await upload(c1.accessToken, 'request');
  await call('GET', f.url, { status: 401 });
  await call('GET', f.url, { token: c2.accessToken, status: 404 });
  await call('POST', '/v1/requests', { token: c2.accessToken, status: 400, body: { professionalId: p1.user.id, description: 'Trocar tomadas da sala', address: 'Rua B, 20', photoIds: [f.id] } });
  req1 = await call('POST', '/v1/requests', { token: c1.accessToken, status: 201, body: { professionalId: p1.user.id, categoryId: 2, description: 'Trocar tomadas da sala', address: 'Rua B, 20', desiredDate: '2099-01-10', photoIds: [f.id] } });
  assert.equal(req1.desiredDate, '2099-01-10');
  await call('GET', f.url, { token: p1.accessToken });
  await call('GET', f.url, { token: p2.accessToken, status: 404 });
  const a = await upload(p1.accessToken, 'avatar');
  assert.equal((await call('PUT', '/v1/me/avatar', { token: p1.accessToken, body: { fileId: a.id } })).avatarUrl, a.url);
  await call('GET', a.url);
});

test('ciclo completo: orçamento, chat, conclusão e avaliação', async () => {
  const C = c1.accessToken, P = p1.accessToken, u = `/v1/requests/${req1.id}`;
  await call('GET', u, { token: c2.accessToken, status: 404 });
  await call('GET', `${u}/messages`, { token: p2.accessToken, status: 404 });
  await call('POST', `${u}/messages`, { token: c2.accessToken, body: { body: 'oi' }, status: 404 });
  assert.equal((await call('GET', u, { token: P })).otherPhone, null);
  const act = (token, body, status) => call('POST', `${u}/actions`, { token, body, status });
  await act(C, { action: 'acknowledge' }, 403);
  assert.equal((await act(P, { action: 'acknowledge' })).acknowledged, true);
  await act(C, { action: 'accept_quote' }, 409);
  const q1 = (await call('POST', `${u}/quotes`, { token: P, status: 201, body: { amountCents: 25000, description: 'Troca de 5 tomadas' } })).quote;
  const q2 = (await call('POST', `${u}/quotes`, { token: P, status: 201, body: { amountCents: 22000, description: 'Com desconto' } })).quote;
  await act(C, { action: 'accept_quote', quoteId: q1.id }, 409);
  assert.equal((await act(C, { action: 'reject_quote', quoteId: q2.id })).status, 'pending');
  const q3 = (await call('POST', `${u}/quotes`, { token: P, status: 201, body: { amountCents: 20000, description: 'Valor final', duration: '2 horas' } })).quote;
  await act(P, { action: 'accept_quote', quoteId: q3.id }, 403);
  const [x, y] = await Promise.all([1, 2].map(() => app.inject({ method: 'POST', url: `${u}/actions`, headers: { authorization: `Bearer ${C}` }, payload: { action: 'accept_quote', quoteId: q3.id } })));
  assert.deepEqual([x.statusCode, y.statusCode].sort(), [200, 409]);
  assert.equal((await call('GET', u, { token: P })).otherPhone, '11988887777');
  const img = await upload(C, 'message');
  await call('POST', `${u}/messages`, { token: C, status: 201, body: { body: 'Pode vir às 9h?', fileId: img.id } });
  assert.equal((await call('GET', u, { token: P })).unreadMessages, 1);
  const msgs = await call('GET', `${u}/messages`, { token: P });
  assert.equal(msgs.items[0].imageUrl, img.url);
  await call('GET', img.url, { token: P });
  assert.equal((await call('GET', u, { token: P })).unreadMessages, 0);
  await call('POST', `${u}/review`, { token: C, body: { rating: 5 }, status: 409 });
  await act(P, { action: 'start' });
  await act(P, { action: 'complete' });
  await act(C, { action: 'cancel' }, 409);
  await call('POST', `${u}/review`, { token: C, body: { rating: 6 }, status: 400 });
  const ph = await upload(C, 'review');
  await call('POST', `${u}/review`, { token: C, status: 201, body: { rating: 4, comment: 'Serviço excelente!', photoIds: [ph.id] } });
  await call('POST', `${u}/review`, { token: C, body: { rating: 1 }, status: 409 });
  const d = await call('GET', `/v1/professionals/${p1.user.id}`, { token: c2.accessToken });
  assert.equal(d.ratingAvg, 4);
  assert.equal(d.reviews[0].authorName, 'Cliente S.');
  assert.equal(d.reviews[0].photos.length, 1);
  const types = (await call('GET', '/v1/notifications', { token: P })).items.map((n) => n.type);
  for (const k of ['new_request', 'quote_rejected', 'quote_accepted', 'new_message', 'new_review', 'account']) assert.ok(types.includes(k), k);
  const ct = (await call('GET', '/v1/notifications', { token: C })).items.map((n) => n.type);
  for (const k of ['request_accepted', 'new_quote', 'service_completed']) assert.ok(ct.includes(k), k);
  await call('POST', '/v1/notifications/read', { token: C, status: 204 });
  assert.equal((await call('GET', '/v1/notifications/unread-count', { token: C })).count, 0);
});

test('serviços, galeria e disponibilidade', async () => {
  const t = p2.accessToken;
  const ph = await upload(t, 'service');
  const s = (await call('POST', '/v1/me/services', { token: t, body: { name: 'Pintura', priceCents: 50000, photoIds: [ph.id] } })).items[0];
  assert.equal(s.photos.length, 1);
  await call('PUT', `/v1/me/services/${s.id}`, { token: p1.accessToken, body: { name: 'Invadido' }, status: 404 });
  assert.equal((await call('PUT', `/v1/me/services/${s.id}`, { token: t, body: { name: 'Pintura interna' } })).items[0].photos.length, 0);
  await call('GET', ph.url, { status: 404 });
  await call('DELETE', `/v1/me/services/${s.id}`, { token: t });
  const g = await upload(t, 'portfolio');
  assert.equal((await call('POST', '/v1/me/professional/portfolio', { token: t, body: { fileIds: [g.id] } })).professional.portfolio.length, 1);
  await call('DELETE', `/v1/me/professional/portfolio/${g.id}`, { token: p1.accessToken, status: 404 });
  await call('DELETE', `/v1/me/professional/portfolio/${g.id}`, { token: t });
  await call('PUT', '/v1/me/professional/availability', { token: t, body: { available: false } });
  await call('POST', '/v1/requests', { token: c1.accessToken, status: 409, body: { professionalId: p2.user.id, description: 'Pintar a sala toda', address: 'Rua B, 20' } });
  const { services, ...edit } = pro(2, '', { city: 'Osasco' });
  assert.equal((await call('PUT', '/v1/me/professional', { token: t, body: edit })).professional.city, 'Osasco');
});

test('recuperação de senha', async () => {
  const original = console.log;
  console.log = (m) => logs.push(m);
  try { await call('POST', '/v1/auth/forgot-password', { body: { email: 'cliente2@teste.com' } }); await new Promise((r) => setTimeout(r, 50)); }
  finally { console.log = original; }
  const code = /código é (\d{6})/.exec(logs.join())[1];
  await call('POST', '/v1/auth/reset-password', { body: { email: 'cliente2@teste.com', code: code === '000000' ? '111111' : '000000', password: 'novaSenha1' }, status: 400 });
  await call('POST', '/v1/auth/reset-password', { body: { email: 'cliente2@teste.com', code, password: 'novaSenha1' } });
  await call('GET', '/v1/me', { token: c2.accessToken, status: 401 });
  c2 = await call('POST', '/v1/auth/login', { body: { email: 'cliente2@teste.com', password: 'novaSenha1' } });
  await call('PUT', '/v1/me/password', { token: c2.accessToken, body: { currentPassword: 'x', newPassword: 'outraSenha1' }, status: 400 });
  await call('PUT', '/v1/me/password', { token: c2.accessToken, body: { currentPassword: 'novaSenha1', newPassword: 'outraSenha1' }, status: 204 });
});

test('administração: denúncias, suspensão, categorias e indicadores', async () => {
  const t = { token: adm.accessToken };
  await call('POST', '/v1/reports', { token: c2.accessToken, body: { userId: p2.user.id, reason: 'Comportamento inadequado' }, status: 201 });
  const r = (await call('GET', '/v1/admin/reports?status=open', t)).items[0];
  await call('POST', `/v1/admin/reports/${r.id}/resolve`, { ...t, body: { status: 'resolved', resolution: 'ok' }, status: 204 });
  await call('POST', `/v1/admin/users/${p2.user.id}/status`, { ...t, body: { status: 'suspended' }, status: 204 });
  await call('GET', '/v1/me', { token: p2.accessToken, status: 401 });
  await call('POST', '/v1/auth/login', { body: { email: 'pro2@teste.com', password: 'senha1234' }, status: 403 });
  assert.equal((await call('GET', '/v1/professionals', { token: c1.accessToken })).items.length, 1);
  const cat = await call('POST', '/v1/admin/categories', { ...t, body: { name: 'Chaveiro' }, status: 201 });
  await call('POST', '/v1/admin/categories', { ...t, body: { name: 'Chaveiro' }, status: 409 });
  await call('PUT', `/v1/admin/categories/${cat.id}`, { ...t, body: { name: 'Chaveiro', active: false } });
  assert.equal((await call('GET', '/v1/categories')).items.length, 12);
  const s = await call('GET', '/v1/admin/stats', t);
  assert.equal(s.completed, 1);
  assert.equal(s.completedCents, 20000);
  const v = (await call('GET', '/v1/admin/reviews', t)).items[0];
  await call('POST', `/v1/admin/reviews/${v.id}/hidden`, { ...t, body: { hidden: true }, status: 204 });
  assert.equal((await call('GET', `/v1/professionals/${p1.user.id}`, { token: c1.accessToken })).ratingCount, 0);
  assert.equal((await call('GET', '/v1/admin/requests?q=jose', t)).items.length, 1);
  assert.ok((await call('GET', '/v1/admin/audit', t)).items.length > 10);
});

test('LGPD: exportação e exclusão de conta', async () => {
  const e = await call('GET', '/v1/me/export', { token: c1.accessToken });
  assert.equal(e.requests.length, 1);
  const r = await call('POST', '/v1/requests', { token: c1.accessToken, status: 201, body: { professionalId: p1.user.id, description: 'Outro serviço elétrico', address: 'Rua B, 20' } });
  await call('DELETE', '/v1/me', { token: c1.accessToken, body: { password: 'errada' }, status: 400 });
  await call('DELETE', '/v1/me', { token: c1.accessToken, body: { password: 'senha1234' }, status: 204 });
  await call('GET', '/v1/me', { token: c1.accessToken, status: 401 });
  const seen = await call('GET', `/v1/requests/${r.id}`, { token: p1.accessToken });
  assert.equal(seen.status, 'cancelled');
  assert.equal(seen.otherName, 'Usuário removido');
  assert.equal(seen.address, '[removido]');
  await call('DELETE', '/v1/me', { token: p1.accessToken, body: { password: 'senha1234' }, status: 204 });
  const left = await db.one(`SELECT count(*)::int AS n FROM users WHERE email LIKE '%cliente1%' OR name LIKE 'Cliente 1%'`);
  assert.equal(left.n, 0);
  for (const p of ['/', '/health', '/privacidade', '/termos', '/excluir-conta']) await call('GET', p);
});
