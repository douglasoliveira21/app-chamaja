import fs from 'node:fs';
import { GoogleAuth } from 'google-auth-library';
import { config } from './config.js';
import { one, query } from './db.js';

let firebase = null;
if (config.firebaseServiceAccount) {
  // Aceita o próprio JSON (em variável de ambiente) ou o caminho do arquivo.
  const value = config.firebaseServiceAccount.trim();
  const credentials = JSON.parse(value.startsWith('{') ? value : fs.readFileSync(value, 'utf8'));
  firebase = {
    projectId: credentials.project_id,
    auth: new GoogleAuth({ credentials, scopes: ['https://www.googleapis.com/auth/firebase.messaging'] }),
  };
}

/** Grava a notificação e envia push, se o Firebase estiver configurado. Chame após o COMMIT. */
export async function notify(userId, type, title, body, requestId = null) {
  try {
    const n = await one(`INSERT INTO notifications (user_id, type, title, body, request_id)
      VALUES ($1,$2,$3,$4,$5) RETURNING id`, [userId, type, title, body, requestId]);
    if (firebase) push(userId, { id: String(n.id), type, title, body, requestId: requestId ?? '' })
      .catch((err) => console.error('Falha ao enviar push:', err.message));
  } catch (err) {
    console.error('Falha ao notificar:', err.message);
  }
}

async function push(userId, data) {
  const tokens = await query('SELECT token FROM device_tokens WHERE user_id = $1', [userId]);
  if (!tokens.length) return;
  const access = await firebase.auth.getAccessToken();
  await Promise.all(tokens.map(async ({ token }) => {
    const res = await fetch(`https://fcm.googleapis.com/v1/projects/${firebase.projectId}/messages:send`, {
      method: 'POST',
      headers: { authorization: `Bearer ${access}`, 'content-type': 'application/json' },
      body: JSON.stringify({ message: { token, data, android: { priority: 'HIGH' } } }),
      signal: AbortSignal.timeout(10_000),
    });
    if (res.status === 404) await query('DELETE FROM device_tokens WHERE token = $1', [token]);
    else if (!res.ok) console.error('FCM respondeu', res.status);
  }));
}
