import fs from 'node:fs/promises';
import { createReadStream } from 'node:fs';
import path from 'node:path';
import { z } from 'zod';
import { config } from './config.js';
import { one, query } from './db.js';
import { auth, fail, fileUrl, parse, resolveSession } from './http.js';

const KINDS = ['avatar', 'portfolio', 'service', 'request', 'message', 'review'];
const PRIVATE = new Set(['request', 'message']);
const diskPath = (id) => path.join(config.uploadDir, id.slice(0, 2), id);

function detectMime(b) {
  if (b.length < 12) return null;
  if (b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return 'image/jpeg';
  if (b.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]))) return 'image/png';
  if (b.toString('latin1', 0, 4) === 'RIFF' && b.toString('latin1', 8, 12) === 'WEBP') return 'image/webp';
  return null;
}

/** Confere se os arquivos pertencem ao usuário, são do tipo certo e ainda não foram usados. */
export async function checkFiles(client, userId, kind, ids) {
  if (!ids.length) return;
  const { n } = await one(`SELECT count(*)::int AS n FROM files f WHERE id = ANY($1::uuid[]) AND owner_id = $2 AND kind = $3
      AND NOT EXISTS (SELECT 1 FROM request_photos x WHERE x.file_id = f.id)
      AND NOT EXISTS (SELECT 1 FROM review_photos x WHERE x.file_id = f.id)
      AND NOT EXISTS (SELECT 1 FROM service_photos x WHERE x.file_id = f.id)
      AND NOT EXISTS (SELECT 1 FROM portfolio_photos x WHERE x.file_id = f.id)
      AND NOT EXISTS (SELECT 1 FROM messages x WHERE x.file_id = f.id)`, [ids, userId, kind], client);
  if (n !== new Set(ids).size) fail(400, 'Uma das fotos é inválida. Envie novamente.', 'invalid_file');
}

export async function deleteFiles(ids) {
  if (!ids.length) return;
  await query('DELETE FROM files WHERE id = ANY($1::uuid[])', [ids]);
  await Promise.all(ids.map((id) => fs.rm(diskPath(id), { force: true })));
}

/** Remove envios que nunca foram associados a nada (mais de 24 h). */
export async function cleanOrphans() {
  const rows = await query(`SELECT id FROM files f WHERE created_at < now() - interval '24 hours'
    AND NOT EXISTS (SELECT 1 FROM users x WHERE x.avatar_id = f.id)
    AND NOT EXISTS (SELECT 1 FROM request_photos x WHERE x.file_id = f.id)
    AND NOT EXISTS (SELECT 1 FROM review_photos x WHERE x.file_id = f.id)
    AND NOT EXISTS (SELECT 1 FROM service_photos x WHERE x.file_id = f.id)
    AND NOT EXISTS (SELECT 1 FROM portfolio_photos x WHERE x.file_id = f.id)
    AND NOT EXISTS (SELECT 1 FROM messages x WHERE x.file_id = f.id) LIMIT 1000`);
  await deleteFiles(rows.map((r) => r.id));
}

export default async function routes(app) {
  app.post('/files', { preHandler: auth(), config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async (req, reply) => {
    const { kind } = parse(z.object({ kind: z.enum(KINDS) }), req.query);
    const part = await req.file();
    if (!part) fail(400, 'Nenhuma imagem enviada.', 'validation');
    const data = await part.toBuffer();
    const mime = detectMime(data);
    if (!mime) fail(400, 'Formato não aceito. Use JPG, PNG ou WebP.', 'invalid_file');
    const { id } = await one('INSERT INTO files (owner_id, kind, mime, size) VALUES ($1,$2,$3,$4) RETURNING id',
      [req.user.id, kind, mime, data.length]);
    await fs.mkdir(path.dirname(diskPath(id)), { recursive: true });
    await fs.writeFile(diskPath(id), data);
    reply.code(201);
    return { id, url: fileUrl(id) };
  });

  app.get('/files/:id', async (req, reply) => {
    const { id } = parse(z.object({ id: z.uuid() }), req.params);
    const f = await one('SELECT * FROM files WHERE id = $1', [id]);
    if (!f) fail(404, 'Imagem não encontrada.', 'not_found');
    if (PRIVATE.has(f.kind)) {
      const user = await resolveSession(req);
      if (!user || user.status !== 'active') fail(401, 'Entre para ver esta imagem.', 'unauthorized');
      if (user.role !== 'admin' && user.id !== f.ownerId) {
        const ok = await one(`SELECT 1 AS ok FROM requests r WHERE (r.client_id = $2 OR r.professional_id = $2) AND (
            EXISTS (SELECT 1 FROM request_photos p WHERE p.request_id = r.id AND p.file_id = $1) OR
            EXISTS (SELECT 1 FROM messages m WHERE m.request_id = r.id AND m.file_id = $1)) LIMIT 1`, [id, user.id]);
        if (!ok) fail(404, 'Imagem não encontrada.', 'not_found');
      }
    }
    try { await fs.access(diskPath(id)); } catch { fail(404, 'Imagem não encontrada.', 'not_found'); }
    reply.type(f.mime)
      .header('cross-origin-resource-policy', 'cross-origin')
      .header('cache-control', PRIVATE.has(f.kind) ? 'private, max-age=86400' : 'public, max-age=31536000, immutable');
    return reply.send(createReadStream(diskPath(id)));
  });
}
