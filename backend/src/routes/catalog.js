import { z } from 'zod';
import { one, query } from '../db.js';
import { audit, auth, fail, parse } from '../http.js';
import { listServices } from './account.js';

const bool = z.enum(['true', 'false']).transform((v) => v === 'true');
const VISIBLE = `u.status = 'active' AND p.approval = 'approved'`;
// A posição pública é arredondada (cerca de 100 m) para não expor o endereço do profissional.
const LAT = 'round(p.lat::numeric, 3)::float8', LNG = 'round(p.lng::numeric, 3)::float8';
const CARD = `u.id, u.name, '/files/' || u.avatar_id AS avatar_url, p.city, p.state, p.available, p.verified,
  p.rating_avg, p.rating_count, ${LAT} AS lat, ${LNG} AS lng,
  (SELECT json_agg(c.name ORDER BY c.sort) FROM professional_categories pc JOIN categories c ON c.id = pc.category_id
    WHERE pc.professional_id = u.id) AS categories,
  (SELECT min(s.price_cents) FROM services s WHERE s.professional_id = u.id AND s.active) AS min_price_cents`;

export default async function routes(app) {
  app.get('/categories', async () => ({ items: await query('SELECT id, name, icon FROM categories WHERE active ORDER BY sort, name') }));

  app.get('/professionals', { preHandler: auth() }, async (req) => {
    const q = parse(z.object({
      q: z.string().trim().max(100).optional(),
      categoryId: z.coerce.number().int().optional(),
      lat: z.coerce.number().min(-90).max(90).optional(),
      lng: z.coerce.number().min(-180).max(180).optional(),
      radiusKm: z.coerce.number().positive().max(20000).optional(),
      minRating: z.coerce.number().min(0).max(5).optional(),
      maxPriceCents: z.coerce.number().int().min(0).optional(),
      available: bool.optional(),
      sort: z.enum(['distance', 'rating', 'price', 'reviews']).default('distance'),
      limit: z.coerce.number().int().min(1).max(100).default(30),
      offset: z.coerce.number().int().min(0).default(0),
    }), req.query);
    const params = [], where = [VISIBLE];
    const add = (v) => `$${params.push(v)}`;
    let distance = 'NULL::float8';
    if (q.lat !== undefined && q.lng !== undefined) {
      const lat = add(q.lat), lng = add(q.lng);
      distance = `f_distance_km(${lat}::float8, ${lng}::float8, ${LAT}, ${LNG})`;
      if (q.radiusKm) {
        where.push(`p.lat BETWEEN ${lat}::float8 - ${add(q.radiusKm / 110 + 0.01)}::float8 AND ${lat}::float8 + $${params.length}::float8`);
        where.push(`${distance} <= ${add(q.radiusKm)}::float8`);
      }
    }
    if (q.categoryId) where.push(`EXISTS (SELECT 1 FROM professional_categories pc WHERE pc.professional_id = u.id AND pc.category_id = ${add(q.categoryId)})`);
    if (q.minRating) where.push(`p.rating_avg >= ${add(q.minRating)}`);
    if (q.available) where.push('p.available');
    if (q.maxPriceCents !== undefined) where.push(`EXISTS (SELECT 1 FROM services s WHERE s.professional_id = u.id AND s.active AND s.price_cents <= ${add(q.maxPriceCents)})`);
    // Cada palavra precisa aparecer no nome, categoria, serviço ou descrição.
    for (const word of (q.q || '').split(/\s+/).filter(Boolean).slice(0, 6)) {
      const w = `'%' || f_norm(${add(word.replace(/[\\%_]/g, '\\$&'))}) || '%'`;
      where.push(`(f_norm(u.name) LIKE ${w} OR f_norm(p.description) LIKE ${w}
        OR EXISTS (SELECT 1 FROM professional_categories pc JOIN categories c ON c.id = pc.category_id WHERE pc.professional_id = u.id AND f_norm(c.name) LIKE ${w})
        OR EXISTS (SELECT 1 FROM services s WHERE s.professional_id = u.id AND s.active AND f_norm(s.name || ' ' || s.description) LIKE ${w}))`);
    }
    const order = {
      distance: 'distance_km NULLS LAST, p.rating_avg DESC', rating: 'p.rating_avg DESC, p.rating_count DESC, distance_km NULLS LAST',
      price: 'min_price_cents NULLS LAST, distance_km NULLS LAST', reviews: 'p.rating_count DESC, p.rating_avg DESC, distance_km NULLS LAST',
    }[q.sort];
    const items = await query(`SELECT ${CARD}, ${distance} AS distance_km FROM professionals p JOIN users u ON u.id = p.user_id
      WHERE ${where.join(' AND ')} ORDER BY ${order}, u.id LIMIT ${add(q.limit + 1)} OFFSET ${add(q.offset)}`, params);
    return { items: items.slice(0, q.limit), hasMore: items.length > q.limit };
  });

  app.get('/professionals/:id', { preHandler: auth() }, async (req) => {
    const { id } = parse(z.object({ id: z.uuid() }), req.params);
    const loc = parse(z.object({ lat: z.coerce.number().min(-90).max(90).optional(), lng: z.coerce.number().min(-180).max(180).optional() }), req.query);
    const p = await one(`SELECT ${CARD}, u.phone, p.description, p.experience, p.hours, p.regions, p.radius_km,
        CASE WHEN $2::float8 IS NULL OR $3::float8 IS NULL THEN NULL ELSE f_distance_km($2::float8, $3::float8, ${LAT}, ${LNG}) END AS distance_km
      FROM professionals p JOIN users u ON u.id = p.user_id WHERE u.id = $1 AND ${VISIBLE}`, [id, loc.lat ?? null, loc.lng ?? null]);
    if (!p) fail(404, 'Este profissional não está mais disponível.', 'not_found');
    if (req.user.role === 'client') {
      await query('INSERT INTO profile_views (professional_id, viewer_id) VALUES ($1,$2) ON CONFLICT DO NOTHING', [id, req.user.id]);
    }
    const photos = await query(`SELECT f.id, '/files/' || f.id AS url FROM portfolio_photos x JOIN files f ON f.id = x.file_id
      WHERE x.professional_id = $1 ORDER BY f.created_at DESC`, [id]);
    return { ...p, portfolio: photos, services: (await listServices(id, true)).items, reviews: await reviews(id, 3, 0) };
  });

  app.get('/professionals/:id/reviews', { preHandler: auth() }, async (req) => {
    const { id } = parse(z.object({ id: z.uuid() }), req.params);
    const q = parse(z.object({ limit: z.coerce.number().int().min(1).max(50).default(20), offset: z.coerce.number().int().min(0).default(0) }), req.query);
    const items = await reviews(id, q.limit + 1, q.offset);
    return { items: items.slice(0, q.limit), hasMore: items.length > q.limit };
  });

  app.get('/me/reviews', { preHandler: auth('client') }, async (req) => ({
    items: await query(`SELECT v.id, v.rating, v.comment, v.created_at, u.name AS author_name, '/files/' || u.avatar_id AS author_avatar_url, '[]'::json AS photos
      FROM reviews v JOIN users u ON u.id = v.professional_id WHERE v.client_id = $1 ORDER BY v.created_at DESC LIMIT 200`, [req.user.id]),
  }));

  app.post('/reports', { preHandler: auth() }, async (req, reply) => {
    const d = parse(z.object({
      userId: z.uuid(), reason: z.string().trim().min(3, 'Escolha um motivo.').max(100), details: z.string().trim().max(2000).default(''),
    }), req.body);
    if (d.userId === req.user.id) fail(400, 'Você não pode denunciar a si mesmo.', 'validation');
    if (!await one(`SELECT 1 AS x FROM users WHERE id = $1 AND role <> 'admin' AND status <> 'deleted'`, [d.userId])) fail(404, 'Usuário não encontrado.', 'not_found');
    const r = await one('INSERT INTO reports (reporter_id, reported_user_id, reason, details) VALUES ($1,$2,$3,$4) RETURNING id',
      [req.user.id, d.userId, d.reason, d.details]);
    await audit(req.user.id, 'report.create', r.id);
    reply.code(201);
    return { message: 'Denúncia enviada. Nossa equipe vai analisar.' };
  });
}

// O público vê somente o primeiro nome e a inicial do sobrenome.
const reviews = (id, limit, offset) => query(`SELECT v.id, v.rating, v.comment, v.created_at,
    CASE WHEN u.status = 'deleted' THEN 'Usuário removido' ELSE split_part(u.name, ' ', 1) ||
      CASE WHEN u.name LIKE '% %' THEN ' ' || left(regexp_replace(u.name, '^.* ', ''), 1) || '.' ELSE '' END END AS author_name,
    '/files/' || u.avatar_id AS author_avatar_url,
    coalesce((SELECT json_agg(json_build_object('id', p.file_id, 'url', '/files/' || p.file_id)) FROM review_photos p WHERE p.review_id = v.id), '[]') AS photos
  FROM reviews v JOIN users u ON u.id = v.client_id WHERE v.professional_id = $1 AND NOT v.hidden
  ORDER BY v.created_at DESC LIMIT $2 OFFSET $3`, [id, limit, offset]);
