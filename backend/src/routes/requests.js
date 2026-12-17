import { z } from 'zod';
import { one, query, tx } from '../db.js';
import { checkFiles } from '../files.js';
import { audit, auth, fail, parse } from '../http.js';
import { notify } from '../notify.js';

const idParam = z.object({ id: z.uuid() });
const photoIds = z.array(z.uuid()).max(8, 'Envie até 8 fotos.').default([]);
const brl = (cents) => (cents / 100).toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });

const SELECT = `SELECT r.id, r.status, r.description, r.address, r.desired_date, r.acknowledged_at IS NOT NULL AS acknowledged,
    r.close_reason, r.created_at, r.updated_at, r.completed_at, r.client_id, r.professional_id, cat.name AS category_name,
    o.id AS other_id, o.name AS other_name, '/files/' || o.avatar_id AS other_avatar_url, o.status = 'deleted' AS other_deleted,
    CASE WHEN r.client_id = $1 OR r.status IN ('accepted','in_progress','completed') THEN o.phone END AS other_phone,
    (SELECT row_to_json(x) FROM (SELECT q.id, q.amount_cents AS "amountCents", q.description, q.duration, q.status, q.created_at AS "createdAt"
       FROM quotes q WHERE q.request_id = r.id AND q.status <> 'replaced' ORDER BY q.created_at DESC LIMIT 1) x) AS quote,
    (SELECT count(*)::int FROM messages m WHERE m.request_id = r.id AND m.sender_id <> $1 AND m.read_at IS NULL) AS unread_messages,
    EXISTS (SELECT 1 FROM reviews v WHERE v.request_id = r.id) AS reviewed
  FROM requests r JOIN users o ON o.id = CASE WHEN r.client_id = $1 THEN r.professional_id ELSE r.client_id END
  LEFT JOIN categories cat ON cat.id = r.category_id WHERE (r.client_id = $1 OR r.professional_id = $1)`;

async function detail(userId, id) {
  const r = await one(`${SELECT} AND r.id = $2`, [userId, id]);
  if (!r) fail(404, 'Solicitação não encontrada.', 'not_found');
  r.photos = await query(`SELECT file_id AS id, '/files/' || file_id AS url FROM request_photos WHERE request_id = $1`, [id]);
  return r;
}
/** Bloqueia a solicitação na transação e confere se o usuário participa dela. */
async function lock(c, userId, id) {
  const r = await one('SELECT * FROM requests WHERE id = $1 AND (client_id = $2 OR professional_id = $2) FOR UPDATE', [id, userId], c);
  if (!r) fail(404, 'Solicitação não encontrada.', 'not_found');
  return r;
}
const expect = (r, ...statuses) => {
  if (!statuses.includes(r.status)) fail(409, 'A situação desta solicitação mudou. Atualize a tela.', 'invalid_state');
};

export default async function routes(app) {
  const member = { preHandler: auth('client', 'professional') };

  app.get('/requests', member, async (req) => {
    const q = parse(z.object({ limit: z.coerce.number().int().min(1).max(200).default(100), offset: z.coerce.number().int().min(0).default(0) }), req.query);
    return { items: await query(`${SELECT} ORDER BY r.updated_at DESC LIMIT $2 OFFSET $3`, [req.user.id, q.limit, q.offset]) };
  });
  app.get('/requests/:id', member, (req) => detail(req.user.id, parse(idParam, req.params).id));

  app.post('/requests', { preHandler: auth('client'), config: { rateLimit: { max: 30, timeWindow: '1 hour' } } }, async (req, reply) => {
    const d = parse(z.object({
      professionalId: z.uuid(), categoryId: z.number().int().nullish(),
      description: z.string().trim().min(10, 'Descreva o serviço com pelo menos 10 caracteres.').max(3000, 'Descrição muito longa.'),
      address: z.string().trim().min(5, 'Informe o endereço do serviço.').max(300, 'Endereço muito longo.'),
      desiredDate: z.iso.date('Data inválida.').nullish(), photoIds,
    }), req.body);
    const yesterday = new Date(Date.now() - 36 * 3600e3).toISOString().slice(0, 10);
    if (d.desiredDate && d.desiredDate < yesterday) fail(400, 'Escolha uma data a partir de hoje.', 'validation');
    const id = await tx(async (c) => {
      const p = await one(`SELECT p.available FROM professionals p JOIN users u ON u.id = p.user_id
        WHERE p.user_id = $1 AND p.approval = 'approved' AND u.status = 'active'`, [d.professionalId], c);
      if (!p) fail(404, 'Este profissional não está mais disponível.', 'not_found');
      if (!p.available) fail(409, 'Este profissional não está recebendo solicitações agora.', 'unavailable');
      if (d.categoryId && !await one('SELECT 1 AS x FROM professional_categories WHERE professional_id = $1 AND category_id = $2', [d.professionalId, d.categoryId], c)) d.categoryId = null;
      await checkFiles(c, req.user.id, 'request', d.photoIds);
      const r = await one(`INSERT INTO requests (client_id, professional_id, category_id, description, address, desired_date)
        VALUES ($1,$2,$3,$4,$5,$6) RETURNING id`, [req.user.id, d.professionalId, d.categoryId ?? null, d.description, d.address, d.desiredDate ?? null], c);
      await query('INSERT INTO request_photos (file_id, request_id) SELECT unnest($1::uuid[]), $2', [d.photoIds, r.id], c);
      await audit(req.user.id, 'request.create', r.id, null, c);
      return r.id;
    });
    await notify(d.professionalId, 'new_request', 'Nova solicitação', `${req.user.name} pediu um orçamento.`, id);
    reply.code(201);
    return detail(req.user.id, id);
  });

  app.post('/requests/:id/quotes', { preHandler: auth('professional') }, async (req, reply) => {
    const { id } = parse(idParam, req.params);
    const d = parse(z.object({
      amountCents: z.number().int().min(1, 'Informe o valor do orçamento.').max(1_000_000_000),
      description: z.string().trim().min(3, 'Descreva o que está incluído.').max(2000), duration: z.string().trim().max(100).default(''),
    }), req.body);
    const r = await tx(async (c) => {
      const r = await lock(c, req.user.id, id);
      expect(r, 'pending', 'quoted');
      await query(`UPDATE quotes SET status = 'replaced' WHERE request_id = $1 AND status = 'pending'`, [id], c);
      await query('INSERT INTO quotes (request_id, amount_cents, description, duration) VALUES ($1,$2,$3,$4)', [id, d.amountCents, d.description, d.duration], c);
      await query(`UPDATE requests SET status = 'quoted', acknowledged_at = coalesce(acknowledged_at, now()), updated_at = now() WHERE id = $1`, [id], c);
      await audit(req.user.id, 'quote.create', id, { amountCents: d.amountCents }, c);
      return r;
    });
    await notify(r.clientId, 'new_quote', 'Novo orçamento', `${req.user.name} enviou um orçamento de ${brl(d.amountCents)}.`, id);
    reply.code(201);
    return detail(req.user.id, id);
  });

  app.post('/requests/:id/actions', member, async (req) => {
    const { id } = parse(idParam, req.params);
    const d = parse(z.object({
      action: z.enum(['acknowledge', 'decline', 'accept_quote', 'reject_quote', 'start', 'complete', 'cancel']),
      quoteId: z.uuid().nullish(), reason: z.string().trim().max(500).default(''),
    }), req.body);
    const isPro = req.user.role === 'professional';
    const only = (pro) => { if (isPro !== pro) fail(403, 'Você não tem permissão para esta ação.', 'forbidden'); };
    let n;
    const r = await tx(async (c) => {
      const r = await lock(c, req.user.id, id);
      const set = (status) => query('UPDATE requests SET status = $2, updated_at = now() WHERE id = $1', [id, status], c);
      const close = (status) => query('UPDATE requests SET status = $2, closed_by = $3, close_reason = $4, updated_at = now() WHERE id = $1',
        [id, status, req.user.id, d.reason || null], c);
      const answerQuote = async (status) => {
        // O cliente responde exatamente ao orçamento que viu na tela.
        const q = await one(`UPDATE quotes SET status = $3 WHERE request_id = $1 AND id = $2 AND status = 'pending' RETURNING id`, [id, d.quoteId ?? null, status], c);
        if (!q) fail(409, 'Este orçamento foi atualizado. Confira o novo valor.', 'invalid_state');
      };
      switch (d.action) {
        case 'acknowledge':
          only(true); expect(r, 'pending');
          if (r.acknowledgedAt) fail(409, 'Você já aceitou esta solicitação.', 'invalid_state');
          await query('UPDATE requests SET acknowledged_at = now(), updated_at = now() WHERE id = $1', [id], c);
          n = ['request_accepted', 'Solicitação aceita', `${req.user.name} aceitou sua solicitação e vai preparar o orçamento.`]; break;
        case 'decline':
          only(true); expect(r, 'pending', 'quoted'); await close('declined');
          n = ['request_declined', 'Solicitação recusada', `${req.user.name} não poderá atender sua solicitação.`]; break;
        case 'accept_quote':
          only(false); expect(r, 'quoted'); await answerQuote('accepted'); await set('accepted');
          n = ['quote_accepted', 'Orçamento aceito', `${req.user.name} aceitou seu orçamento.`]; break;
        case 'reject_quote':
          only(false); expect(r, 'quoted'); await answerQuote('rejected'); await set('pending');
          n = ['quote_rejected', 'Orçamento recusado', `${req.user.name} recusou seu orçamento. Você pode enviar outro.`]; break;
        case 'start':
          only(true); expect(r, 'accepted'); await set('in_progress');
          n = ['service_started', 'Serviço em andamento', `${req.user.name} iniciou o serviço.`]; break;
        case 'complete':
          expect(r, 'in_progress');
          await query(`UPDATE requests SET status = 'completed', completed_at = now(), updated_at = now() WHERE id = $1`, [id], c);
          n = ['service_completed', 'Serviço concluído', isPro ? `${req.user.name} concluiu o serviço. Conte como foi.` : `${req.user.name} confirmou a conclusão do serviço.`]; break;
        case 'cancel':
          if (isPro) expect(r, 'accepted', 'in_progress'); else expect(r, 'pending', 'quoted', 'accepted', 'in_progress');
          await close('cancelled');
          n = ['request_cancelled', 'Serviço cancelado', `${req.user.name} cancelou.`]; break;
      }
      await audit(req.user.id, `request.${d.action}`, id, d.reason ? { reason: d.reason } : null, c);
      return r;
    });
    await notify(isPro ? r.clientId : r.professionalId, ...n, id);
    return detail(req.user.id, id);
  });

  app.post('/requests/:id/review', { preHandler: auth('client') }, async (req, reply) => {
    const { id } = parse(idParam, req.params);
    const d = parse(z.object({
      rating: z.number().int().min(1, 'Escolha de 1 a 5 estrelas.').max(5), comment: z.string().trim().max(1000).default(''), photoIds,
    }), req.body);
    const r = await tx(async (c) => {
      const r = await lock(c, req.user.id, id);
      expect(r, 'completed');
      if (await one('SELECT 1 AS x FROM reviews WHERE request_id = $1', [id], c)) fail(409, 'Você já avaliou este serviço.', 'already_reviewed');
      await checkFiles(c, req.user.id, 'review', d.photoIds);
      const v = await one('INSERT INTO reviews (request_id, client_id, professional_id, rating, comment) VALUES ($1,$2,$3,$4,$5) RETURNING id',
        [id, req.user.id, r.professionalId, d.rating, d.comment], c);
      await query('INSERT INTO review_photos (file_id, review_id) SELECT unnest($1::uuid[]), $2', [d.photoIds, v.id], c);
      await updateRating(r.professionalId, c);
      await audit(req.user.id, 'review.create', v.id, { rating: d.rating }, c);
      return r;
    });
    await notify(r.professionalId, 'new_review', 'Nova avaliação', `${req.user.name} avaliou seu serviço com ${d.rating} ${d.rating === 1 ? 'estrela' : 'estrelas'}.`, id);
    reply.code(201);
    return detail(req.user.id, id);
  });

  // ---- Chat ----
  app.get('/requests/:id/messages', member, async (req) => {
    const { id } = parse(idParam, req.params);
    const { after } = parse(z.object({ after: z.coerce.number().int().min(0).default(0) }), req.query);
    if (!await one('SELECT 1 AS x FROM requests WHERE id = $1 AND (client_id = $2 OR professional_id = $2)', [id, req.user.id])) fail(404, 'Conversa não encontrada.', 'not_found');
    await query('UPDATE messages SET read_at = now() WHERE request_id = $1 AND sender_id <> $2 AND read_at IS NULL', [id, req.user.id]);
    const items = await query(`SELECT * FROM (SELECT id, request_id, sender_id, body, '/files/' || file_id AS image_url, created_at
      FROM messages WHERE request_id = $1 AND id > $2 ORDER BY id DESC LIMIT 300) x ORDER BY id`, [id, after]);
    return { items };
  });

  app.post('/requests/:id/messages', { preHandler: auth('client', 'professional'), config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async (req, reply) => {
    const { id } = parse(idParam, req.params);
    const d = parse(z.object({ body: z.string().trim().max(4000, 'Mensagem muito longa.').default(''), fileId: z.uuid().nullish() }), req.body);
    if (!d.body && !d.fileId) fail(400, 'Escreva uma mensagem.', 'validation');
    const r = await one(`SELECT r.client_id, r.professional_id, o.status AS other_status FROM requests r
      JOIN users o ON o.id = CASE WHEN r.client_id = $2 THEN r.professional_id ELSE r.client_id END
      WHERE r.id = $1 AND (r.client_id = $2 OR r.professional_id = $2)`, [id, req.user.id]);
    if (!r) fail(404, 'Conversa não encontrada.', 'not_found');
    if (r.otherStatus !== 'active') fail(409, 'Esta pessoa não está mais disponível.', 'unavailable');
    const m = await tx(async (c) => {
      if (d.fileId) await checkFiles(c, req.user.id, 'message', [d.fileId]);
      return one(`INSERT INTO messages (request_id, sender_id, body, file_id) VALUES ($1,$2,$3,$4)
        RETURNING id, request_id, sender_id, body, '/files/' || file_id AS image_url, created_at`, [id, req.user.id, d.body, d.fileId ?? null], c);
    });
    await notify(r.clientId === req.user.id ? r.professionalId : r.clientId, 'new_message', req.user.name, d.body.slice(0, 140) || 'Enviou uma foto', id);
    reply.code(201);
    return m;
  });
}

export const updateRating = (professionalId, c) => query(`UPDATE professionals p SET rating_avg = x.a, rating_count = x.n
  FROM (SELECT coalesce(avg(rating), 0) AS a, count(*)::int AS n FROM reviews WHERE professional_id = $1 AND NOT hidden) x WHERE p.user_id = $1`, [professionalId], c);
