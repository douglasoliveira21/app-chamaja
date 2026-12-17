// Contas de TESTE para desenvolvimento. Cria tudo pela própria API em execução (npm run dev).
// Uso: npm run demo-data            Senha de todas as contas: Teste1234
// Admin de teste: admin@teste.local (senha Teste1234xx)  |  Cliente: ana@teste.local  |  Profissional: joao@teste.local
import fs from 'node:fs/promises';

const base = process.env.API_URL || 'http://localhost:3000';
if (!/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/.test(base)) throw new Error('Dados de teste só podem ser criados em localhost.');
const password = 'Teste1234';

async function api(method, path, { token, body } = {}) {
  const form = body instanceof FormData;
  const r = await fetch(base + path, { method, body: form ? body : body && JSON.stringify(body),
    headers: { ...(token && { authorization: `Bearer ${token}` }), ...(body && !form && { 'content-type': 'application/json' }) } });
  const data = r.status === 204 ? null : await r.json();
  if (!r.ok) throw new Error(`${method} ${path}: ${data.message}`);
  return data;
}
async function avatar(token, name) {
  const form = new FormData();
  form.append('file', new Blob([await fs.readFile(new URL(`./demo/${name}.jpg`, import.meta.url))], { type: 'image/jpeg' }), 'a.jpg');
  const f = await api('POST', '/files?kind=avatar', { token, body: form });
  await api('PUT', '/v1/me/avatar', { token, body: { fileId: f.id } });
}
const base0 = { password, acceptTerms: true };
const electric = [['Instalação elétrica', 15000], ['Manutenção e reparos', 12000], ['Troca de tomadas e interruptores', 8000], ['Instalação de luminárias', 9000], ['Outros serviços elétricos', null]];
// Posições em torno da Praça da Sé, São Paulo (-23.5505, -46.6333)
const pros = [
  ['joao', 'João Silva', '11144477735', -23.5474, -46.6333, ['Eletricista'], 'Eletricista residencial e comercial. Instalação, manutenção e reparos elétricos em geral.', electric],
  ['carlos', 'Carlos Mendes', '22255588846', -23.5450, -46.6430, ['Eletricista'], 'Instalações elétricas e quadros de distribuição.', electric.slice(0, 3)],
  ['rafael', 'Rafael Lima', '33366699957', -23.5600, -46.6190, ['Eletricista', 'Ar-condicionado'], 'Elétrica e instalação de ar-condicionado split.', [['Instalação de ar-condicionado', 35000]]],
  ['marcos', 'Marcos Pereira', '52998224725', -23.5660, -46.6460, ['Encanador'], 'Conserto de vazamentos, troca de registros e desentupimento.', [['Conserto de vazamento', 14000]]],
];
const { items: cats } = await api('GET', '/v1/categories');
const admin = await api('POST', '/v1/auth/login', { body: { email: 'admin@teste.local', password: 'Teste1234xx' } })
  .catch(() => { throw new Error('Crie antes o admin de teste: veja docs/INSTALACAO.md'); });
const ana = await api('POST', '/v1/auth/register', { body: { ...base0, name: 'Ana Paula', email: 'ana@teste.local', phone: '11900000001' } });
await avatar(ana.accessToken, 'ana');
let n = 2;
for (const [key, name, document, lat, lng, categories, description, services] of pros) {
  const p = await api('POST', '/v1/auth/register/professional', { body: { ...base0, name, email: `${key}@teste.local`, phone: `1190000000${n++}`, document, lat, lng, description,
    address: 'Rua de Teste, 100', city: 'São Paulo', state: 'SP', experience: '10 anos de experiência', hours: 'Segunda a sexta, 8h às 18h', regions: 'Centro e zona sul', radiusKm: 20,
    categoryIds: cats.filter((c) => categories.includes(c.name)).map((c) => c.id), services: services.map(([s, priceCents]) => ({ name: s, priceCents })) } });
  await avatar(p.accessToken, key);
  await api('POST', `/v1/admin/professionals/${p.user.id}/approval`, { token: admin.accessToken, body: { approval: 'approved' } });
  await api('POST', `/v1/admin/professionals/${p.user.id}/verified`, { token: admin.accessToken, body: { verified: key === 'joao' } });
  // Um serviço concluído e avaliado, passando pelo fluxo real.
  const r = await api('POST', '/v1/requests', { token: ana.accessToken, body: { professionalId: p.user.id, description: 'Serviço de teste concluído', address: 'Praça da Sé, 1' } });
  const q = await api('POST', `/v1/requests/${r.id}/quotes`, { token: p.accessToken, body: { amountCents: 18000, description: 'Mão de obra inclusa', duration: '2 horas' } });
  const act = (token, action, quoteId) => api('POST', `/v1/requests/${r.id}/actions`, { token, body: { action, quoteId } });
  await act(ana.accessToken, 'accept_quote', q.quote.id); await act(p.accessToken, 'start'); await act(p.accessToken, 'complete');
  await api('POST', `/v1/requests/${r.id}/review`, { token: ana.accessToken, body: { rating: key === 'carlos' ? 4 : 5, comment: 'Serviço excelente! Resolveu o problema rápido e com muita qualidade.' } });
}
console.log('Contas de teste criadas. Veja os e-mails e a senha no início de scripts/demo-data.js.');
