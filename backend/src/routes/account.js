import { z } from 'zod';
import { one, query, tx } from '../db.js';
import { checkFiles, deleteFiles } from '../files.js';
import { audit, auth, fail, fileUrl, parse } from '../http.js';
import { notify } from '../notify.js';
import { hashPassword, verifyPassword } from '../security.js';
import { password, personName, phone } from './auth.js';

const text = (max) => z.string().trim().max(max, `Use no máximo ${max} caracteres.`);
export const professionalFields = {
  address: text(200).min(5, 'Informe seu endereço.'),
  city: text(80).min(2, 'Informe a cidade.'),
  state: z.string().trim().toUpperCase().regex(/^[A-Z]{2}$/, 'Informe a sigla do estado.'),
  lat: z.number().min(-90).max(90),
  lng: z.number().min(-180).max(180),
  description: text(2000).min(10, 'Conte um pouco sobre seu trabalho (mínimo de 10 caracteres).'),
  experience: text(1000).default(''),
  hours: text(300).default(''),
  regions: text(500).default(''),
  radiusKm: z.number().int().min(1).max(500).default(20),
  categoryIds: z.array(z.number().int()).min(1, 'Escolha pelo menos uma categoria.').max(8, 'Escolha até 8 categorias.'),
};

export async function saveProfessional(c, id, d, document) {
  const v = [id, d.address, d.city, d.state, d.lat, d.lng, d.description, d.experience, d.hours, d.regions, d.radiusKm];
  if (document) {
    await query(`INSERT INTO professionals (user_id, address, city, state, lat, lng, description, experience, hours, regions, radius_km, document)
      VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)`, [...v, document], c);
  } else {
    await query(`UPDATE professionals SET address=$2, city=$3, state=$4, lat=$5, lng=$6, description=$7, experience=$8,
      hours=$9, regions=$10, radius_km=$11 WHERE user_id=$1`, v, c);
  }
  const ids = [...new Set(d.categoryIds)];
  const { n } = await one('SELECT count(*)::int AS n FROM categories WHERE id = ANY($1::int[])', [ids], c);
  if (n !== ids.length) fail(400, 'Categoria inválida.', 'validation');
  await query('DELETE FROM professional_categories WHERE professional_id = $1', [id], c);
  await query('INSERT INTO professional_categories SELECT $1, unnest($2::int[])', [id, ids], c);
}

/** Dados da própria conta. */
export async function me(id) {
  const u = await one(`SELECT id, role, name, email, phone, avatar_id, password_hash IS NOT NULL AS has_password FROM users WHERE id = $1`, [id]);
  const { avatarId, ...rest } = u;
  const out = { ...rest, avatarUrl: fileUrl(avatarId), professional: null };
  if (u.role === 'professional') {
    const p = await one(`SELECT document, address, city, state, lat, lng, description, experience, hours, regions, radius_km,
      available, approval, rejection_reason, verified, rating_avg, rating_count FROM professionals WHERE user_id = $1`, [id]);
    const cats = await query('SELECT category_id FROM professional_categories WHERE professional_id = $1', [id]);
    const photos = await query(`SELECT p.file_id FROM portfolio_photos p JOIN files f ON f.id = p.file_id
      WHERE p.professional_id = $1 ORDER BY f.created_at DESC`, [id]);
    out.professional = { ...p, categoryIds: cats.map((c) => c.categoryId), portfolio: photos.map((x) => ({ id: x.fileId, url: fileUrl(x.fileId) })) };
  }
  return out;
}

export default async function routes(app) {
  const pro = { preHandler: auth('professional') };

  app.get('/me', { preHandler: auth() }, (req) => me(req.user.id));

  app.patch('/me', { preHandler: auth() }, async (req) => {
    const d = parse(z.object({ name: personName, phone }), req.body);
    await query('UPDATE users SET name = $2, phone = $3 WHERE id = $1', [req.user.id, d.name, d.phone]);
    await audit(req.user.id, 'user.update', req.user.id);
    return me(req.user.id);
  });

  app.put('/me/avatar', { preHandler: auth() }, async (req) => {
    const { fileId } = parse(z.object({ fileId: z.uuid() }), req.body);
    const old = await tx(async (c) => {
      await checkFiles(c, req.user.id, 'avatar', [fileId]);
      const o = await one('SELECT avatar_id FROM users WHERE id = $1 FOR UPDATE', [req.user.id], c);
      await query('UPDATE users SET avatar_id = $2 WHERE id = $1', [req.user.id, fileId], c);
      return o.avatarId;
    });
    if (old && old !== fileId) await deleteFiles([old]);
    return me(req.user.id);
  });

  app.put('/me/password', { preHandler: auth() }, async (req, reply) => {
    const d = parse(z.object({ currentPassword: z.string().max(128).default(''), newPassword: password }), req.body);
    const u = await one('SELECT password_hash FROM users WHERE id = $1', [req.user.id]);
    if (u.passwordHash && !await verifyPassword(d.currentPassword, u.passwordHash)) fail(400, 'Senha atual incorreta.', 'invalid_credentials');
    await query('UPDATE users SET password_hash = $2 WHERE id = $1', [req.user.id, await hashPassword(d.newPassword)]);
    await query('DELETE FROM sessions WHERE user_id = $1 AND id <> $2', [req.user.id, req.user.sessionId]);
    await audit(req.user.id, 'auth.password_change', req.user.id);
    await notify(req.user.id, 'account', 'Senha alterada', 'Sua senha foi alterada e os outros aparelhos foram desconectados.');
    reply.code(204);
  });

  /** LGPD: cópia dos dados pessoais. */
  app.get('/me/export', { preHandler: auth() }, async (req) => {
    const id = req.user.id;
    return {
      exportedAt: new Date(),
      account: await me(id),
      services: await query('SELECT name, description, price_cents, active, created_at FROM services WHERE professional_id = $1', [id]),
      requests: await query(`SELECT id, description, address, desired_date, status, created_at FROM requests WHERE client_id = $1 OR professional_id = $1`, [id]),
      messages: await query('SELECT request_id, body, created_at FROM messages WHERE sender_id = $1 ORDER BY id', [id]),
      reviews: await query('SELECT rating, comment, created_at FROM reviews WHERE client_id = $1', [id]),
      reports: await query('SELECT reason, details, created_at FROM reports WHERE reporter_id = $1', [id]),
    };
  });

  /** Exclui a conta: cancela serviços abertos, apaga dados pessoais e arquivos e anonimiza o histórico. */
  app.delete('/me', { preHandler: auth('client', 'professional') }, async (req, reply) => {
    const d = parse(z.object({ password: z.string().max(128).default('') }), req.body);
    const id = req.user.id;
    const u = await one('SELECT password_hash FROM users WHERE id = $1', [id]);
    if (u.passwordHash && !await verifyPassword(d.password, u.passwordHash)) fail(400, 'Senha incorreta.', 'invalid_credentials');
    const { files, others } = await tx(async (c) => {
      const others = await query(`UPDATE requests SET status = 'cancelled', closed_by = $1, close_reason = 'Conta excluída', updated_at = now()
        WHERE (client_id = $1 OR professional_id = $1) AND status IN ('pending','quoted','accepted','in_progress')
        RETURNING id, CASE WHEN client_id = $1 THEN professional_id ELSE client_id END AS other_id`, [id], c);
      const files = await query('SELECT id FROM files WHERE owner_id = $1', [id], c);
      await query(`UPDATE requests SET description = '[removido]', address = '[removido]' WHERE client_id = $1`, [id], c);
      await query(`UPDATE messages SET body = '[mensagem removida]' WHERE sender_id = $1`, [id], c);
      await query(`UPDATE professionals SET document = NULL, address = '', city = '', state = 'XX', lat = 0, lng = 0, description = '',
        experience = '', hours = '', regions = '', available = false, approval = 'rejected' WHERE user_id = $1`, [id], c);
      for (const t of ['services', 'professional_categories']) await query(`DELETE FROM ${t} WHERE professional_id = $1`, [id], c);
      for (const t of ['sessions', 'notifications', 'password_resets']) await query(`DELETE FROM ${t} WHERE user_id = $1`, [id], c);
      await query('DELETE FROM profile_views WHERE viewer_id = $1', [id], c);
      await query(`UPDATE users SET name = 'Usuário removido', email = $2, phone = NULL, password_hash = NULL, google_sub = NULL,
        avatar_id = NULL, status = 'deleted', deleted_at = now() WHERE id = $1`, [id, `removido-${id}@removido.invalid`], c);
      await audit(id, 'user.delete', id, null, c);
      return { files, others };
    });
    await deleteFiles(files.map((f) => f.id));
    for (const o of others) await notify(o.otherId, 'request_cancelled', 'Solicitação cancelada', 'A outra pessoa encerrou a conta.', o.id);
    reply.code(204);
  });

  app.put('/me/device', { preHandler: auth() }, async (req, reply) => {
    const { token } = parse(z.object({ token: z.string().min(20).max(4096) }), req.body);
    await query(`INSERT INTO device_tokens (token, user_id, session_id) VALUES ($1,$2,$3) ON CONFLICT (token)
      DO UPDATE SET user_id = EXCLUDED.user_id, session_id = EXCLUDED.session_id, updated_at = now()`, [token, req.user.id, req.user.sessionId]);
    reply.code(204);
  });

  // ---- Notificações ----
  app.get('/notifications', { preHandler: auth() }, async (req) => {
    const { before } = parse(z.object({ before: z.coerce.number().int().optional() }), req.query);
    const items = await query(`SELECT id, type, title, body, request_id, read_at IS NOT NULL AS read, created_at FROM notifications
      WHERE user_id = $1 AND ($2::bigint IS NULL OR id < $2) ORDER BY id DESC LIMIT 50`, [req.user.id, before ?? null]);
    return { items };
  });
  app.get('/notifications/unread-count', { preHandler: auth() }, (req) =>
    one('SELECT count(*)::int AS count FROM notifications WHERE user_id = $1 AND read_at IS NULL', [req.user.id]));
  app.post('/notifications/read', { preHandler: auth() }, async (req, reply) => {
    await query('UPDATE notifications SET read_at = now() WHERE user_id = $1 AND read_at IS NULL', [req.user.id]);
    reply.code(204);
  });

  // ---- Área do profissional ----
  app.put('/me/professional', pro, async (req) => {
    const d = parse(z.object(professionalFields), req.body);
    await tx(async (c) => {
      await saveProfessional(c, req.user.id, d);
      // Quem foi recusado volta para a fila de análise ao corrigir o cadastro.
      await query(`UPDATE professionals SET approval = 'pending', rejection_reason = NULL WHERE user_id = $1 AND approval = 'rejected'`, [req.user.id], c);
      await audit(req.user.id, 'professional.update', req.user.id, null, c);
    });
    return me(req.user.id);
  });

  app.put('/me/professional/availability', pro, async (req) => {
    const { available } = parse(z.object({ available: z.boolean() }), req.body);
    await query('UPDATE professionals SET available = $2 WHERE user_id = $1', [req.user.id, available]);
    return me(req.user.id);
  });

  app.get('/me/professional/dashboard', pro, (req) => one(`SELECT
      (SELECT count(*)::int FROM requests WHERE professional_id = $1) AS received,
      (SELECT count(*)::int FROM requests WHERE professional_id = $1 AND status = 'pending') AS awaiting_quote,
      (SELECT count(*)::int FROM requests WHERE professional_id = $1 AND status = 'quoted') AS pending_quotes,
      (SELECT count(*)::int FROM requests WHERE professional_id = $1 AND status IN ('accepted','in_progress')) AS hired,
      (SELECT count(*)::int FROM requests WHERE professional_id = $1 AND status = 'completed') AS completed,
      (SELECT count(*)::int FROM profile_views WHERE professional_id = $1) AS profile_views,
      rating_avg, rating_count FROM professionals WHERE user_id = $1`, [req.user.id]));

  app.post('/me/professional/portfolio', pro, async (req) => {
    const { fileIds } = parse(z.object({ fileIds: z.array(z.uuid()).min(1).max(10) }), req.body);
    await tx(async (c) => {
      await one('SELECT user_id FROM professionals WHERE user_id = $1 FOR UPDATE', [req.user.id], c);
      await checkFiles(c, req.user.id, 'portfolio', fileIds);
      const { n } = await one('SELECT count(*)::int AS n FROM portfolio_photos WHERE professional_id = $1', [req.user.id], c);
      if (n + fileIds.length > 30) fail(400, 'A galeria aceita até 30 fotos.', 'validation');
      await query('INSERT INTO portfolio_photos (file_id, professional_id) SELECT unnest($1::uuid[]), $2', [fileIds, req.user.id], c);
    });
    return me(req.user.id);
  });
  app.delete('/me/professional/portfolio/:id', pro, async (req) => {
    const { id } = parse(z.object({ id: z.uuid() }), req.params);
    const r = await one('DELETE FROM portfolio_photos WHERE file_id = $1 AND professional_id = $2 RETURNING file_id', [id, req.user.id]);
    if (!r) fail(404, 'Foto não encontrada.', 'not_found');
    await deleteFiles([id]);
    return me(req.user.id);
  });

  // ---- Serviços oferecidos ----
  const serviceBody = z.object({
    name: text(100).min(2, 'Informe o nome do serviço.'),
    description: text(1000).default(''),
    priceCents: z.number().int().min(0).max(100_000_000).nullish(),
    active: z.boolean().default(true),
    photoIds: z.array(z.uuid()).max(8, 'Use até 8 fotos por serviço.').default([]),
  });
  const saveService = async (userId, d, id) => {
    const removed = await tx(async (c) => {
      const v = [userId, d.name, d.description, d.priceCents ?? null, d.active];
      const s = id
        ? await one('UPDATE services SET name=$2, description=$3, price_cents=$4, active=$5 WHERE professional_id=$1 AND id=$6 RETURNING id', [...v, id], c)
        : await one('INSERT INTO services (professional_id, name, description, price_cents, active) VALUES ($1,$2,$3,$4,$5) RETURNING id', v, c);
      if (!s) fail(404, 'Serviço não encontrado.', 'not_found');
      const current = (await query('SELECT file_id FROM service_photos WHERE service_id = $1', [s.id], c)).map((x) => x.fileId);
      const added = d.photoIds.filter((x) => !current.includes(x));
      await checkFiles(c, userId, 'service', added);
      await query('INSERT INTO service_photos (file_id, service_id) SELECT unnest($1::uuid[]), $2', [added, s.id], c);
      return current.filter((x) => !d.photoIds.includes(x));
    });
    await deleteFiles(removed);
    return listServices(userId, false);
  };
  app.get('/me/services', pro, (req) => listServices(req.user.id, false));
  app.post('/me/services', pro, (req) => saveService(req.user.id, parse(serviceBody, req.body)));
  app.put('/me/services/:id', pro, (req) =>
    saveService(req.user.id, parse(serviceBody, req.body), parse(z.object({ id: z.uuid() }), req.params).id));
  app.delete('/me/services/:id', pro, async (req) => {
    const { id } = parse(z.object({ id: z.uuid() }), req.params);
    const photos = await query(`SELECT p.file_id FROM service_photos p JOIN services s ON s.id = p.service_id
      WHERE s.id = $1 AND s.professional_id = $2`, [id, req.user.id]);
    const r = await one('DELETE FROM services WHERE id = $1 AND professional_id = $2 RETURNING id', [id, req.user.id]);
    if (!r) fail(404, 'Serviço não encontrado.', 'not_found');
    await deleteFiles(photos.map((x) => x.fileId));
    return listServices(req.user.id, false);
  });
}

export async function listServices(professionalId, onlyActive) {
  const items = await query(`SELECT s.id, s.name, s.description, s.price_cents, s.active,
      coalesce((SELECT json_agg(json_build_object('id', p.file_id, 'url', '/files/' || p.file_id)) FROM service_photos p WHERE p.service_id = s.id), '[]') AS photos
    FROM services s WHERE s.professional_id = $1 AND (s.active OR NOT $2::boolean) ORDER BY s.created_at`, [professionalId, onlyActive]);
  return { items };
}
