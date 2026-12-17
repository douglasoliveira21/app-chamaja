import { z } from 'zod';
import { OAuth2Client } from 'google-auth-library';
import { config } from '../config.js';
import { one, query, tx } from '../db.js';
import { audit, auth, fail, parse } from '../http.js';
import { ensureMail, sendMail } from '../mail.js';
import { hashPassword, newToken, resetCode, sha256, validDocument, verifyPassword } from '../security.js';
import { me, professionalFields, saveProfessional } from './account.js';

export const email = z.string().trim().toLowerCase().pipe(z.email('Informe um e-mail válido.'));
export const phone = z.string().transform((v) => v.replace(/\D/g, '').replace(/^55(?=\d{10,11}$)/, ''))
  .refine((v) => /^\d{10,11}$/.test(v), 'Informe um telefone com DDD.');
export const personName = z.string().trim().min(3, 'Informe seu nome completo.').max(120, 'Nome muito longo.');
export const password = z.string().min(8, 'A senha precisa ter pelo menos 8 caracteres.').max(128, 'Senha muito longa.')
  .refine((v) => /[A-Za-z]/.test(v) && /\d/.test(v), 'A senha precisa ter letras e números.');
const acceptTerms = z.literal(true, { error: 'Aceite os termos e a política de privacidade para continuar.' });
const google = config.googleClientId ? new OAuth2Client(config.googleClientId) : null;

async function createSession(userId, client) {
  const accessToken = newToken(), refreshToken = newToken();
  await query(`INSERT INTO sessions (user_id, access_hash, access_expires, refresh_hash, refresh_expires)
    VALUES ($1,$2, now() + interval '1 hour', $3, now() + interval '60 days')`,
  [userId, sha256(accessToken), sha256(refreshToken)], client);
  return { accessToken, refreshToken };
}
const session = async (userId) => ({ ...(await createSession(userId)), user: await me(userId) });

async function insertUser(role, d, client) {
  if (await one('SELECT 1 AS x FROM users WHERE email = $1', [d.email], client)) {
    fail(409, 'Já existe uma conta com este e-mail.', 'email_taken');
  }
  return one(`INSERT INTO users (role, name, email, phone, password_hash, terms_accepted_at)
    VALUES ($1,$2,$3,$4,$5, now()) RETURNING id`, [role, d.name, d.email, d.phone, await hashPassword(d.password)], client);
}

export default async function routes(app) {
  const strict = { config: { rateLimit: { max: config.production ? 10 : 200, timeWindow: '1 minute' } } };

  app.post('/auth/register', strict, async (req, reply) => {
    const d = parse(z.object({ name: personName, email, phone, password, acceptTerms }), req.body);
    const u = await insertUser('client', d);
    await audit(u.id, 'user.register', u.id, { role: 'client' });
    reply.code(201);
    return session(u.id);
  });

  app.post('/auth/register/professional', strict, async (req, reply) => {
    const d = parse(z.object({
      name: personName, email, phone, password, acceptTerms,
      document: z.string().transform((v) => v.toUpperCase().replace(/[^0-9A-Z]/g, '')).refine(validDocument, 'CPF ou CNPJ inválido.'),
      ...professionalFields,
      services: z.array(z.object({
        name: z.string().trim().min(2, 'Informe o nome do serviço.').max(100),
        priceCents: z.number().int().min(0).max(100_000_000).nullish(),
      })).max(30).default([]),
    }), req.body);
    const id = await tx(async (c) => {
      const u = await insertUser('professional', d, c);
      if (await one('SELECT 1 AS x FROM professionals WHERE document = $1', [d.document], c)) {
        fail(409, 'Já existe um cadastro com este CPF ou CNPJ.', 'document_taken');
      }
      await saveProfessional(c, u.id, d, d.document);
      for (const s of d.services) {
        await query('INSERT INTO services (professional_id, name, price_cents) VALUES ($1,$2,$3)', [u.id, s.name, s.priceCents ?? null], c);
      }
      await audit(u.id, 'user.register', u.id, { role: 'professional' }, c);
      return u.id;
    });
    reply.code(201);
    return session(id);
  });

  app.post('/auth/login', strict, async (req) => {
    const d = parse(z.object({ email, password: z.string().min(1, 'Informe a senha.').max(128) }), req.body);
    const u = await one(`SELECT id, password_hash, status FROM users WHERE email = $1 AND status <> 'deleted'`, [d.email]);
    if (!await verifyPassword(d.password, u?.passwordHash)) {
      await audit(u?.id ?? null, 'auth.login_failed', u?.id);
      fail(401, 'E-mail ou senha incorretos.', 'invalid_credentials');
    }
    if (u.status === 'suspended') fail(403, 'Sua conta está suspensa. Fale com o suporte.', 'suspended');
    await audit(u.id, 'auth.login', u.id);
    return session(u.id);
  });

  app.post('/auth/google', strict, async (req) => {
    if (!google) fail(503, 'O login com Google não está configurado.', 'google_unavailable');
    const d = parse(z.object({ idToken: z.string().min(10), acceptTerms: z.boolean().default(false) }), req.body);
    let g;
    try {
      g = (await google.verifyIdToken({ idToken: d.idToken, audience: config.googleClientId })).getPayload();
    } catch { fail(401, 'Não foi possível validar sua conta Google.', 'invalid_credentials'); }
    if (!g.email_verified) fail(401, 'Confirme o e-mail da sua conta Google.', 'invalid_credentials');
    const mail = g.email.toLowerCase();
    let u = await one('SELECT id, status, role FROM users WHERE google_sub = $1', [g.sub]);
    if (!u) {
      const existing = await one('SELECT id, status, role FROM users WHERE email = $1', [mail]);
      // O e-mail de cadastro não é confirmado; por isso não vinculamos contas automaticamente.
      if (existing) fail(409, 'Já existe uma conta com este e-mail. Entre com sua senha.', 'email_taken');
      if (!d.acceptTerms) fail(428, 'Aceite os termos para criar sua conta.', 'terms_required');
      u = await one(`INSERT INTO users (role, name, email, google_sub, terms_accepted_at)
        VALUES ('client',$1,$2,$3,now()) RETURNING id, status, role`, [g.name || mail.split('@')[0], mail, g.sub]);
      await audit(u.id, 'user.register', u.id, { role: 'client', google: true });
    }
    if (u.status !== 'active') fail(403, 'Sua conta está suspensa. Fale com o suporte.', 'suspended');
    await audit(u.id, 'auth.login', u.id, { google: true });
    return session(u.id);
  });

  app.post('/auth/refresh', { config: { rateLimit: { max: 60, timeWindow: '1 minute' } } }, async (req) => {
    const { refreshToken } = parse(z.object({ refreshToken: z.string().min(10).max(200) }), req.body);
    const access = newToken(), refresh = newToken();
    const s = await one(`UPDATE sessions s SET access_hash = $2, access_expires = now() + interval '1 hour',
        refresh_hash = $3, refresh_expires = now() + interval '60 days'
      FROM users u WHERE u.id = s.user_id AND u.status = 'active' AND s.refresh_hash = $1 AND s.refresh_expires > now()
      RETURNING s.id`, [sha256(refreshToken), sha256(access), sha256(refresh)]);
    if (!s) fail(401, 'Sua sessão expirou. Entre novamente.', 'unauthorized');
    return { accessToken: access, refreshToken: refresh };
  });

  app.post('/auth/logout', { preHandler: auth() }, async (req, reply) => {
    await query('DELETE FROM sessions WHERE id = $1', [req.user.sessionId]);
    reply.code(204);
  });

  app.post('/auth/forgot-password', strict, async (req) => {
    ensureMail();
    const d = parse(z.object({ email }), req.body);
    const u = await one(`SELECT id, name FROM users WHERE email = $1 AND status = 'active'`, [d.email]);
    if (u) {
      const code = resetCode();
      await query(`INSERT INTO password_resets (user_id, code_hash, expires_at) VALUES ($1,$2, now() + interval '15 minutes')
        ON CONFLICT (user_id) DO UPDATE SET code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at, attempts = 0`,
      [u.id, sha256(u.id + code)]);
      sendMail(d.email, 'Seu código para redefinir a senha',
        `Olá, ${u.name}.\n\nSeu código é ${code}. Ele vale por 15 minutos.\n\nSe você não pediu a troca de senha, ignore este e-mail.`)
        .catch((err) => req.log.error({ err: err.message }, 'Falha ao enviar e-mail'));
    }
    return { message: 'Se o e-mail estiver cadastrado, você receberá um código em instantes.' };
  });

  app.post('/auth/reset-password', strict, async (req) => {
    const d = parse(z.object({ email, code: z.string().regex(/^\d{6}$/, 'O código tem 6 números.'), password }), req.body);
    const r = await one(`UPDATE password_resets p SET attempts = attempts + 1 FROM users u
      WHERE u.id = p.user_id AND u.email = $1 AND u.status = 'active' AND p.expires_at > now() AND p.attempts < 5
      RETURNING p.user_id, p.code_hash`, [d.email]);
    if (!r || r.codeHash !== sha256(r.userId + d.code)) fail(400, 'Código inválido ou expirado.', 'invalid_code');
    const hash = await hashPassword(d.password);
    await tx(async (c) => {
      await query('UPDATE users SET password_hash = $2 WHERE id = $1', [r.userId, hash], c);
      await query('DELETE FROM password_resets WHERE user_id = $1', [r.userId], c);
      await query('DELETE FROM sessions WHERE user_id = $1', [r.userId], c);
      await audit(r.userId, 'auth.password_reset', r.userId, null, c);
    });
    return { message: 'Senha alterada. Entre com a nova senha.' };
  });
}
