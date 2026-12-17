const $ = (id) => document.getElementById(id);
let session = JSON.parse(sessionStorage.getItem('chamaja') || 'null');
let refreshing;

async function raw(path, method, body) {
  return fetch(`/v1${path}`, {
    method,
    headers: { ...(session && { authorization: `Bearer ${session.accessToken}` }), ...(body && { 'content-type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
}
async function refresh() {
  const r = await fetch('/v1/auth/refresh', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ refreshToken: session.refreshToken }) });
  if (!r.ok) { logout(); throw new Error('Sua sessão expirou. Entre novamente.'); }
  save(await r.json());
}
async function api(path, method = 'GET', body) {
  let r = await raw(path, method, body);
  if (r.status === 401 && session) {
    await (refreshing ??= refresh().finally(() => { refreshing = null; }));
    r = await raw(path, method, body);
  }
  const data = r.status === 204 ? null : await r.json();
  if (!r.ok) throw new Error(data.message);
  return data;
}
function save(s) { session = s; sessionStorage.setItem('chamaja', JSON.stringify({ accessToken: s.accessToken, refreshToken: s.refreshToken })); }
function logout() { session = null; sessionStorage.removeItem('chamaja'); $('panel').hidden = true; $('login').hidden = false; }

/** Cria elementos sempre com textContent: dados de usuários nunca viram HTML. */
function el(tag, props = {}, ...children) {
  const n = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) k in n ? (n[k] = v) : n.setAttribute(k, v);
  n.append(...children.filter((c) => c !== null && c !== undefined && c !== false));
  return n;
}
const small = (t) => t && el('small', { textContent: t });
const tag = ([text, kind]) => el('span', { className: `tag ${kind || ''}`, textContent: text });
const date = (v) => new Date(v).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' });
const brl = (c) => (c == null ? '—' : (c / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' }));
const USER = { active: ['Ativa', 'ok'], suspended: ['Suspensa', 'bad'], deleted: ['Excluída'] };
const APPROVAL = { pending: ['Em análise', 'warn'], approved: ['Aprovado', 'ok'], rejected: ['Recusado', 'bad'] };
const STATUS = { pending: ['Aguardando orçamento', 'warn'], quoted: ['Orçamento enviado', 'warn'], accepted: ['Aceito', 'ok'], in_progress: ['Em andamento', 'ok'], completed: ['Concluído', 'ok'], cancelled: ['Cancelado', 'bad'], declined: ['Recusado', 'bad'] };
const REPORT = { open: ['Aberta', 'warn'], resolved: ['Resolvida', 'ok'], dismissed: ['Descartada'] };

function ask({ title, text = '', caption, value = '', required, ok }) {
  return new Promise((resolve) => {
    $('d-title').textContent = title; $('d-text').textContent = text; $('d-ok').textContent = ok;
    $('d-label').hidden = !caption; $('d-caption').textContent = caption || '';
    $('d-input').value = value; $('d-input').required = Boolean(caption && required);
    $('dialog').returnValue = '';
    $('dialog').onclose = () => resolve($('dialog').returnValue === 'ok' ? { value: $('d-input').value.trim() } : null);
    $('dialog').showModal();
  });
}
function say(text, error) { $('message').textContent = text; $('message').className = error ? 'error' : ''; }
const button = (label, run, className = '') => el('button', {
  textContent: label, className, onclick: async (e) => {
    e.target.disabled = true;
    try { if (await run() !== false) { await render(); say('Alteração salva.'); } } catch (err) { say(err.message, true); } finally { e.target.disabled = false; }
  },
});
const post = (path, body) => api(`/admin${path}`, 'POST', body);

function suspend(u) {
  return u.status === 'suspended'
    ? button('Reativar', () => post(`/users/${u.id}/status`, { status: 'active' }))
    : button('Suspender', async () => {
      const r = await ask({ title: `Suspender ${u.name}?`, text: 'A pessoa sai de todos os aparelhos e não consegue entrar até ser reativada.', caption: 'Motivo (registro interno)', ok: 'Suspender' });
      return r ? post(`/users/${u.id}/status`, { status: 'suspended', reason: r.value }) : false;
    }, 'danger');
}
function doc(v) {
  if (!v) return '';
  return v.length === 11 ? v.replace(/(...)(...)(...)(..)/, '$1.$2.$3-$4') : v.replace(/(..)(...)(...)(....)(..)/, '$1.$2.$3/$4-$5');
}
async function editCategory(c = {}) {
  const r = await ask({ title: c.id ? 'Renomear categoria' : 'Nova categoria', caption: 'Nome', value: c.name || '', required: true, ok: 'Salvar' });
  if (!r) return false;
  const body = { name: r.value, icon: c.icon || 'other', sort: c.sort ?? 115, active: c.active ?? true };
  return c.id ? api(`/admin/categories/${c.id}`, 'PUT', body) : post('/categories', body);
}
const resolveReport = (r, status, ok) => async () => {
  const a = await ask({ title: `${ok} denúncia?`, caption: 'O que foi feito', required: true, ok });
  return a ? post(`/reports/${r.id}/resolve`, { status, resolution: a.value }) : false;
};

const pages = {
  resumo: { title: 'Resumo', async draw(root) {
    const s = await api('/admin/stats');
    root.replaceChildren(el('div', { className: 'stats' }, ...[
      [s.pendingProfessionals, 'Cadastros em análise'], [s.openReports, 'Denúncias abertas'], [s.clients, 'Clientes'], [s.professionals, 'Profissionais ativos'],
      [s.requests30d, 'Solicitações em 30 dias'], [s.requests, 'Solicitações no total'], [s.completed, 'Serviços concluídos'],
      [brl(s.completedCents), 'Valor dos serviços concluídos'], [s.ratingAvg ?? '—', 'Nota média'],
    ].map(([v, t]) => el('div', {}, el('b', { textContent: v }), el('span', { textContent: t })))));
  } },
  profissionais: { title: 'Profissionais', url: '/admin/users?role=professional', search: true, filter: ['approval', { '': 'Todos', pending: 'Em análise', approved: 'Aprovados', rejected: 'Recusados' }],
    head: ['Profissional', 'Documento e local', 'Atuação', 'Situação', 'Ações'],
    row: (u) => [
      [u.name, small(u.email), small(u.phone), small(`Desde ${date(u.createdAt)}`)],
      [doc(u.document), small(`${u.address}, ${u.city}/${u.state}`)],
      [(u.categories || []).join(', '), small(u.description), small(u.experience)],
      [tag(USER[u.status]), ' ', tag(APPROVAL[u.approval]), u.verified ? ' ' : null, u.verified && tag(['Verificado', 'ok']), small(u.rejectionReason), small(`${u.ratingAvg} (${u.ratingCount} avaliações)`)],
      [el('div', { className: 'actions' },
        u.approval !== 'approved' && button('Aprovar', () => post(`/professionals/${u.id}/approval`, { approval: 'approved' }), 'primary'),
        u.approval !== 'rejected' && button('Recusar', async () => {
          const r = await ask({ title: `Recusar ${u.name}?`, text: 'O motivo será enviado ao profissional, que poderá corrigir o cadastro.', caption: 'Motivo', required: true, ok: 'Recusar' });
          return r ? post(`/professionals/${u.id}/approval`, { approval: 'rejected', reason: r.value }) : false;
        }),
        button(u.verified ? 'Remover selo' : 'Dar selo', () => post(`/professionals/${u.id}/verified`, { verified: !u.verified })), suspend(u))],
    ] },
  clientes: { title: 'Clientes', url: '/admin/users?role=client', search: true, head: ['Cliente', 'Contato', 'Cadastro', 'Situação', 'Ações'],
    row: (u) => [[u.name], [u.email, small(u.phone)], [date(u.createdAt)], [tag(USER[u.status])], [suspend(u)]] },
  denuncias: { title: 'Denúncias', url: '/admin/reports?', filter: ['status', { open: 'Abertas', '': 'Todas', resolved: 'Resolvidas', dismissed: 'Descartadas' }],
    head: ['Denúncia', 'Denunciado', 'Autor', 'Situação', 'Ações'],
    row: (r) => [[r.reason, small(r.details), small(date(r.createdAt))], [r.reportedName, small(r.reportedRole === 'client' ? 'Cliente' : 'Profissional'), tag(USER[r.reportedStatus])], [r.reporterName], [tag(REPORT[r.status]), small(r.resolution)],
      [r.status === 'open' && el('div', { className: 'actions' }, button('Resolver', resolveReport(r, 'resolved', 'Resolver'), 'primary'), button('Descartar', resolveReport(r, 'dismissed', 'Descartar')),
        r.reportedStatus === 'active' && suspend({ id: r.reportedUserId, name: r.reportedName, status: 'active' }))]] },
  solicitacoes: { title: 'Solicitações', url: '/admin/requests?', search: true, head: ['Descrição', 'Cliente', 'Profissional', 'Valor', 'Situação'],
    row: (r) => [[r.description.slice(0, 160), small(date(r.createdAt))], [r.clientName], [r.professionalName], [brl(r.amountCents)], [tag(STATUS[r.status])]] },
  avaliacoes: { title: 'Avaliações', url: '/admin/reviews?', search: true, head: ['Nota', 'Comentário', 'Cliente', 'Profissional', 'Ações'],
    row: (v) => [[`${v.rating} de 5`], [v.comment || '—', small(date(v.createdAt))], [v.clientName], [v.professionalName],
      [v.hidden && tag(['Oculta', 'bad']), ' ', button(v.hidden ? 'Mostrar' : 'Ocultar', () => post(`/reviews/${v.id}/hidden`, { hidden: !v.hidden }))]] },
  categorias: { title: 'Categorias', url: '/admin/categories', single: true, action: ['Nova categoria', () => editCategory()], head: ['Nome', 'Profissionais', 'Situação', 'Ações'],
    row: (c) => [[c.name], [c.professionals], [tag(c.active ? ['Ativa', 'ok'] : ['Inativa'])], [el('div', { className: 'actions' }, button('Renomear', () => editCategory(c)),
      button(c.active ? 'Desativar' : 'Ativar', () => api(`/admin/categories/${c.id}`, 'PUT', { name: c.name, icon: c.icon, sort: c.sort, active: !c.active })))]] },
  registros: { title: 'Registros', url: '/admin/audit?', search: true, head: ['Data', 'Operação', 'Quem', 'Detalhes'],
    row: (a) => [[date(a.createdAt)], [a.action], [a.actorName || '—'], [small(a.entityId), small(a.data && JSON.stringify(a.data))]] },
};

let current, state = {}, version = 0;
async function load(page, body, offset, v) {
  const qs = new URLSearchParams({ ...(page.single ? {} : { limit: 50, offset }), ...Object.fromEntries(Object.entries(state).filter(([, x]) => x)) });
  const { items } = await api(page.url + (page.single ? '' : (page.url.endsWith('?') ? '' : '&') + qs));
  if (v !== version) return;
  for (const i of items) body.append(el('tr', {}, ...page.row(i).map((c) => el('td', {}, ...c.filter((x) => x !== null && x !== undefined && x !== false && x !== '').map((x) => (x instanceof Node ? x : String(x)))))));
  return items.length;
}
async function render() {
  const page = pages[current], v = ++version, root = $('content');
  if (page.draw) return page.draw(root);
  const body = el('tbody');
  const n = await load(page, body, 0, v);
  if (v !== version) return;
  if (!n) return root.replaceChildren(el('p', { className: 'empty', textContent: 'Nada por aqui.' }));
  root.replaceChildren(el('div', { className: 'wrap' }, el('table', {}, el('thead', {}, el('tr', {}, ...page.head.map((h) => el('th', { textContent: h })))), body)));
  if (!page.single && n === 50) {
    const more = el('button', { className: 'more', textContent: 'Carregar mais', onclick: async () => { try { if (await load(page, body, body.children.length, v) < 50) more.remove(); } catch (e) { say(e.message, true); } } });
    root.append(more);
  }
}
async function open() {
  if (!session) return logout();
  current = pages[location.hash.slice(1)] ? location.hash.slice(1) : 'resumo';
  const page = pages[current];
  state = page.filter ? { [page.filter[0]]: Object.keys(page.filter[1])[0] } : {};
  $('login').hidden = true; $('panel').hidden = false; $('title').textContent = page.title; say(''); $('content').replaceChildren();
  $('nav').replaceChildren(...Object.entries(pages).map(([k, p]) => { const a = el('a', { href: `#${k}`, textContent: p.title }); if (k === current) a.setAttribute('aria-current', 'page'); return a; }));
  let timer;
  const go = () => render().catch((e) => say(e.message, true));
  $('tools').replaceChildren(...[
    page.filter && (() => { const s = el('select', { 'aria-label': 'Filtrar', onchange: (e) => { state[page.filter[0]] = e.target.value; go(); } }, ...Object.entries(page.filter[1]).map(([value, textContent]) => el('option', { value, textContent }))); return s; })(),
    page.search && el('input', { type: 'search', placeholder: current === 'registros' ? 'Buscar operação' : 'Buscar por nome', 'aria-label': 'Buscar', oninput: (e) => { state.q = e.target.value; clearTimeout(timer); timer = setTimeout(go, 300); } }),
    page.action && button(page.action[0], page.action[1], 'primary'),
  ].filter(Boolean));
  go();
}
$('login-form').onsubmit = async (e) => {
  e.preventDefault(); $('login-error').textContent = '';
  try {
    const s = await api('/auth/login', 'POST', Object.fromEntries(new FormData(e.target)));
    if (s.user.role !== 'admin') throw new Error('Esta conta não tem acesso ao painel.');
    save(s); e.target.reset(); open();
  } catch (err) { $('login-error').textContent = err.message; }
};
$('logout').onclick = async () => { await api('/auth/logout', 'POST').catch(() => {}); logout(); };
window.onhashchange = open;
open();
