import path from 'node:path';
import Fastify from 'fastify';
import helmet from '@fastify/helmet';
import multipart from '@fastify/multipart';
import rateLimit from '@fastify/rate-limit';
import fastifyStatic from '@fastify/static';
import { config, root } from './config.js';
import { query } from './db.js';
import { ApiError } from './http.js';
import files from './files.js';
import authRoutes from './routes/auth.js';
import account from './routes/account.js';
import catalog from './routes/catalog.js';
import requests from './routes/requests.js';
import admin from './routes/admin.js';
import { deletionPage, homePage, privacyPage, termsPage } from './legal.js';

export async function buildApp({ logger = true } = {}) {
  const app = Fastify({
    trustProxy: config.trustProxy || false,
    bodyLimit: 256 * 1024,
    logger: logger && {
      // Não registra parâmetros de consulta: eles podem conter a localização do usuário.
      serializers: { req: (r) => ({ method: r.method, url: r.url.split('?')[0], ip: r.ip }) },
    },
  });

  app.setErrorHandler((err, req, reply) => {
    if (err instanceof ApiError) return reply.code(err.statusCode).send({ error: err.code, message: err.message });
    if (err.code === '23505') return reply.code(409).send({ error: 'conflict', message: 'Este registro já existe.' });
    if (err.statusCode === 429) return reply.code(429).send({ error: 'rate_limit', message: 'Muitas tentativas. Aguarde um minuto e tente de novo.' });
    if (err.statusCode === 413) return reply.code(413).send({ error: 'too_large', message: 'A imagem passa do limite de 8 MB.' });
    if (err.statusCode >= 400 && err.statusCode < 500) return reply.code(err.statusCode).send({ error: 'bad_request', message: 'Requisição inválida.' });
    req.log.error(err);
    return reply.code(500).send({ error: 'internal', message: 'Algo deu errado no servidor. Tente novamente.' });
  });
  app.setNotFoundHandler((req, reply) => reply.code(404).send({ error: 'not_found', message: 'Endereço não encontrado.' }));

  await app.register(helmet, {
    contentSecurityPolicy: { directives: { defaultSrc: ["'self'"], imgSrc: ["'self'", 'blob:', 'data:'], upgradeInsecureRequests: null } },
    hsts: config.production,
  });
  await app.register(rateLimit, { max: 400, timeWindow: '1 minute' });
  await app.register(multipart, { limits: { fileSize: 8 * 1024 * 1024, files: 1 } });
  await app.register(fastifyStatic, { root: path.join(root, 'admin'), prefix: '/admin/', redirect: true });

  app.get('/health', async () => { await query('SELECT 1'); return { status: 'ok' }; });
  for (const [url, page] of [['/', homePage], ['/privacidade', privacyPage], ['/termos', termsPage], ['/excluir-conta', deletionPage]]) {
    app.get(url, (req, reply) => reply.type('text/html; charset=utf-8').send(page()));
  }

  await app.register(async (v1) => {
    for (const r of [authRoutes, account, catalog, requests]) await v1.register(r);
    await v1.register(admin, { prefix: '/admin' });
  }, { prefix: '/v1' });
  await app.register(files);
  return app;
}
