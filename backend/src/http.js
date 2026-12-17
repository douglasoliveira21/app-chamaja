import { one, query } from './db.js';
import { sha256 } from './security.js';

export class ApiError extends Error {
  constructor(statusCode, message, code = 'error') {
    super(message);
    this.statusCode = statusCode;
    this.code = code;
  }
}
export const fail = (status, message, code) => { throw new ApiError(status, message, code); };

/** Valida dados com zod e responde 400 com mensagem legível. */
export function parse(schema, data) {
  const r = schema.safeParse(data ?? {});
  if (r.success) return r.data;
  const issue = r.error.issues[0];
  fail(400, issue.code === 'custom' || !/^(Invalid|Too|Unrecognized)/.test(issue.message)
    ? issue.message : `Campo inválido: ${issue.path.join('.') || 'dados'}`, 'validation');
}

export async function resolveSession(req) {
  const m = /^Bearer (.+)$/.exec(req.headers.authorization || '');
  if (!m) return null;
  return one(`SELECT u.id, u.role, u.name, u.email, u.status, s.id AS session_id
    FROM sessions s JOIN users u ON u.id = s.user_id
    WHERE s.access_hash = $1 AND s.access_expires > now()`, [sha256(m[1])]);
}

/** Exige sessão válida, conta ativa e, se informado, um dos perfis. */
export const auth = (...roles) => async (req) => {
  const user = await resolveSession(req);
  if (!user) fail(401, 'Sua sessão expirou. Entre novamente.', 'unauthorized');
  if (user.status !== 'active') fail(403, 'Sua conta está suspensa. Fale com o suporte.', 'suspended');
  if (roles.length && !roles.includes(user.role)) fail(403, 'Você não tem permissão para esta ação.', 'forbidden');
  req.user = user;
};

export const audit = (actorId, action, entityId, data, client) =>
  query('INSERT INTO audit_logs (actor_id, action, entity_id, data) VALUES ($1,$2,$3,$4)',
    [actorId, action, entityId ?? null, data ?? null], client);

export const fileUrl = (id) => (id ? `/files/${id}` : null);
