import { fileURLToPath } from 'node:url';
import path from 'node:path';
import fs from 'node:fs';

export const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const envFile = path.join(root, '.env');
if (fs.existsSync(envFile)) process.loadEnvFile(envFile);

const e = process.env;
export const config = {
  production: e.NODE_ENV === 'production',
  port: Number(e.PORT || 3000),
  host: e.HOST || '0.0.0.0',
  databaseUrl: e.DATABASE_URL,
  databaseSsl: e.DATABASE_SSL === 'true',
  uploadDir: path.resolve(root, e.UPLOAD_DIR || 'uploads'),
  trustProxy: Number(e.TRUST_PROXY || 0),
  smtpUrl: e.SMTP_URL,
  mailFrom: e.MAIL_FROM || 'ChamaJá <nao-responda@localhost>',
  googleClientId: e.GOOGLE_CLIENT_ID,
  firebaseServiceAccount: e.FIREBASE_SERVICE_ACCOUNT,
  companyName: e.COMPANY_NAME || 'ChamaJá',
  privacyEmail: e.PRIVACY_EMAIL || '',
};
