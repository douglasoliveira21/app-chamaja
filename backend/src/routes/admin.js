import { z } from 'zod';
import { one, query, tx } from '../db.js';
import { audit, auth, fail, parse } from '../http.js';
import { notify } from '../notify.js';
import { updateRating } from './requests.js';

const uuid = z.object({ id: z.uuid() });
const page = { limit: z.coerce.number().int().min(1).max(100).default(50), offset: z.coerce.number().int().min(0).default(0), q: z.string().trim().max(100).default('') };
const like = (q) => `%${q.replace(/[\\%_]/g, '\\$&')}%`;

export default async function routes(app) {
  app.addHook('preHandler', auth('admin'));

  app.get('/stats', () => one(`SELECT
    (SELECT count(*)::int FROM users WHERE role = 'client' AND status <> 'deleted') AS clients,
    (SELECT count(*)::int FROM professionals p JOIN users u ON u.id = p.user_id WHERE p.approval = 'approved' AND u.status = 'active') AS professionals,
    (SELECT count(*)::int FROM professionals p JOIN users u ON u.id = p.user_id WHERE p.approval = 'pending' AND u.status = 'active') AS pending_professionals,
    (SELECT count(*)::int FROM requests) AS requests,
    (SELECT count(*)::int FROM requests WHERE created_at > now() - interval '30 days') AS requests_30d,
    (SELECT count(*)::int FROM requests WHERE status = 'completed') AS completed,
    (SELECT count(*)::int FROM reports WHERE status = 'open') AS open_reports,
    (SELECT round(avg(rating), 2) FROM reviews WHERE NOT hidden) AS rating_avg,
    (SELECT coalesce(sum(q.amount_cents), 0)::bigint FROM quotes q JOIN requests r ON r.id = q.request_id
      WHERE q.status = 'accepted' AND r.status = 'completed') AS completed_cents`));

  app.get('/users', async (req) => {
    const q = parse(z.object({ ...page, role: z.enum(['client', 'professional']), approval: z.enum(['pending', 'approved', 'rejected']).optional() }), req.query);
    return { items: await query(`SELECT u.id, u.name, u.email, u.phone, u.status, u.created_at, '/files/' || u.avatar_id AS avatar_url,
        p.document, p.address, p.city, p.state, p.description, p.experience, p.approval, p.rejection_reason, p.verified, p.rating_avg, p.rating_count,
        (SELECT json_agg(c.name) FROM professional_categories pc JOIN categories c ON c.id = pc.category_id WHERE pc.professional_id = u.id) AS categories
      FROM users u LEFT JOIN professionals p ON p.user_id = u.id
      WHERE u.role = $1 AND u.status <> 'deleted' AND ($2::text IS NULL OR p.approval = $2) AND (f_norm(u.name) LIKE f_norm($3) OR u.email LIKE lower($3))
      ORDER BY u.created_at DESC LIMIT $4 OFFSET $5`, [q.role, q.approval ?? null, like(q.q), q.limit, q.offset]) };
  });

  app.post('/users/:id/status', async (req, reply) => {
    const { id } = parse(uuid, req.params);
    const d = parse(z.object({ status: z.enum(['active', 'suspended']), reason: z.string().trim().max(500).default('') }), req.body);
    await tx(async (c) => {
      const u = await one(`UPDATE users SET status = $2 WHERE id = $1 AND role <> 'admin' AND status <> 'deleted' RETURNING id`, [id, d.status], c);
      if (!u) fail(404, 'Usuário não encontrado.', 'not_found');
      if (d.status === 'suspended') await query('DELETE FROM sessions WHERE user_id = $1', [id], c);
      await audit(req.user.id, `user.${d.status}`, id, { reason: d.reason }, c);
    });
    if (d.status === 'active') await notify(id, 'account', 'Conta reativada', 'Sua conta foi reativada.');
    reply.code(204);
  });

  app.post('/professionals/:id/approval', async (req, reply) => {
    const { id } = parse(uuid, req.params);
    const d = parse(z.object({ approval: z.enum(['approved', 'rejected']), reason: z.string().trim().max(500).default('') }), req.body);
    if (d.approval === 'rejected' && !d.reason) fail(400, 'Informe o motivo da recusa.', 'validation');
    const p = await one(`UPDATE professionals p SET approval = $2, rejection_reason = $3 FROM users u
      WHERE u.id = p.user_id AND u.status <> 'deleted' AND p.user_id = $1 RETURNING p.user_id`,
    [id, d.approval, d.approval === 'rejected' ? d.reason : null]);
    if (!p) fail(404, 'Profissional não encontrado.', 'not_found');
    await audit(req.user.id, `professional.${d.approval}`, id, { reason: d.reason });
    await notify(id, 'account', ...(d.approval === 'approved'
      ? ['Cadastro aprovado', 'Seu perfil já aparece para os clientes.'] : ['Cadastro não aprovado', d.reason]));
    reply.code(204);
  });

  app.post('/professionals/:id/verified', async (req, reply) => {
    const { id } = parse(uuid, req.params);
    const { verified } = parse(z.object({ verified: z.boolean() }), req.body);
    if (!await one('UPDATE professionals SET verified = $2 WHERE user_id = $1 RETURNING user_id', [id, verified])) fail(404, 'Profissional não encontrado.', 'not_found');
    await audit(req.user.id, 'professional.verified', id, { verified });
    reply.code(204);
  });

  app.get('/categories', async () => ({ items: await query(`SELECT c.*, (SELECT count(*)::int FROM professional_categories pc WHERE pc.category_id = c.id) AS professionals
    FROM categories c ORDER BY sort, name`) }));
  const category = z.object({ name: z.string().trim().min(2, 'Informe o nome.').max(60), icon: z.string().trim().max(30).default('other'), sort: z.number().int().default(100), active: z.boolean().default(true) });
  app.post('/categories', async (req, reply) => {
    const d = parse(category, req.body);
    const c = await one('INSERT INTO categories (name, icon, sort, active) VALUES ($1,$2,$3,$4) RETURNING *', [d.name, d.icon, d.sort, d.active]);
    await audit(req.user.id, 'category.create', c.id, d);
    reply.code(201);
    return c;
  });
  app.put('/categories/:id', async (req) => {
    const { id } = parse(z.object({ id: z.coerce.number().int() }), req.params);
    const d = parse(category, req.body);
    const c = await one('UPDATE categories SET name=$2, icon=$3, sort=$4, active=$5 WHERE id=$1 RETURNING *', [id, d.name, d.icon, d.sort, d.active]);
    if (!c) fail(404, 'Categoria não encontrada.', 'not_found');
    await audit(req.user.id, 'category.update', id, d);
    return c;
  });

  app.get('/requests', async (req) => {
    const q = parse(z.object(page), req.query);
    return { items: await query(`SELECT r.id, r.status, r.description, r.created_at, r.updated_at, c.name AS client_name, p.name AS professional_name,
        (SELECT amount_cents FROM quotes q WHERE q.request_id = r.id AND q.status IN ('pending','accepted')) AS amount_cents
      FROM requests r JOIN users c ON c.id = r.client_id JOIN users p ON p.id = r.professional_id
      WHERE f_norm(c.name) LIKE f_norm($1) OR f_norm(p.name) LIKE f_norm($1) ORDER BY r.created_at DESC LIMIT $2 OFFSET $3`, [like(q.q), q.limit, q.offset]) };
  });

  app.get('/reviews', async (req) => {
    const q = parse(z.object(page), req.query);
    return { items: await query(`SELECT v.id, v.rating, v.comment, v.hidden, v.created_at, c.name AS client_name, p.name AS professional_name
      FROM reviews v JOIN users c ON c.id = v.client_id JOIN users p ON p.id = v.professional_id
      WHERE f_norm(c.name) LIKE f_norm($1) OR f_norm(p.name) LIKE f_norm($1) ORDER BY v.created_at DESC LIMIT $2 OFFSET $3`, [like(q.q), q.limit, q.offset]) };
  });
  app.post('/reviews/:id/hidden', async (req, reply) => {
    const { id } = parse(uuid, req.params);
    const { hidden } = parse(z.object({ hidden: z.boolean() }), req.body);
    await tx(async (c) => {
      const v = await one('UPDATE reviews SET hidden = $2 WHERE id = $1 RETURNING professional_id', [id, hidden], c);
      if (!v) fail(404, 'Avaliação não encontrada.', 'not_found');
      await updateRating(v.professionalId, c);
      await audit(req.user.id, 'review.hidden', id, { hidden }, c);
    });
    reply.code(204);
  });

  app.get('/reports', async (req) => {
    const q = parse(z.object({ ...page, status: z.enum(['open', 'resolved', 'dismissed']).optional() }), req.query);
    return { items: await query(`SELECT r.id, r.reason, r.details, r.status, r.resolution, r.created_at, r.reported_user_id,
        a.name AS reporter_name, b.name AS reported_name, b.role AS reported_role, b.status AS reported_status
      FROM reports r JOIN users a ON a.id = r.reporter_id JOIN users b ON b.id = r.reported_user_id
      WHERE ($1::text IS NULL OR r.status = $1) ORDER BY r.created_at DESC LIMIT $2 OFFSET $3`, [q.status ?? null, q.limit, q.offset]) };
  });
  app.post('/reports/:id/resolve', async (req, reply) => {
    const { id } = parse(uuid, req.params);
    const d = parse(z.object({ status: z.enum(['resolved', 'dismissed']), resolution: z.string().trim().max(1000).default('') }), req.body);
    const r = await one('UPDATE reports SET status = $2, resolution = $3, resolved_at = now() WHERE id = $1 RETURNING reporter_id', [id, d.status, d.resolution]);
    if (!r) fail(404, 'Denúncia não encontrada.', 'not_found');
    await audit(req.user.id, `report.${d.status}`, id, { resolution: d.resolution });
    await notify(r.reporterId, 'account', 'Denúncia analisada', 'Obrigado pelo aviso. Nossa equipe concluiu a análise.');
    reply.code(204);
  });

  app.get('/audit', async (req) => {
    const q = parse(z.object(page), req.query);
    return { items: await query(`SELECT a.id, a.action, a.entity_id, a.data, a.created_at, u.name AS actor_name FROM audit_logs a
      LEFT JOIN users u ON u.id = a.actor_id WHERE a.action LIKE $1 ORDER BY a.id DESC LIMIT $2 OFFSET $3`, [like(q.q), q.limit, q.offset]) };
  });
}
