import crypto from 'node:crypto';
import { promisify } from 'node:util';

const scrypt = promisify(crypto.scrypt);
const N = 32768, r = 8, p = 1, maxmem = 64 * 1024 * 1024;

export async function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const key = await scrypt(password, salt, 64, { N, r, p, maxmem });
  return `scrypt$${N}$${salt.toString('base64')}$${key.toString('base64')}`;
}
const dummy = await hashPassword(crypto.randomUUID());

/** Sempre executa o cálculo, mesmo sem hash, para não revelar se o e-mail existe. */
export async function verifyPassword(password, stored) {
  const [, n, salt, key] = (stored || dummy).split('$');
  const expected = Buffer.from(key, 'base64');
  const actual = await scrypt(password, Buffer.from(salt, 'base64'), expected.length, { N: Number(n), r, p, maxmem });
  return crypto.timingSafeEqual(actual, expected) && Boolean(stored);
}
export const newToken = () => crypto.randomBytes(32).toString('base64url');
export const sha256 = (v) => crypto.createHash('sha256').update(v).digest('hex');
export const resetCode = () => String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');

/** Valida dígitos verificadores de CPF ou CNPJ (incluindo o CNPJ alfanumérico). */
export function validDocument(d) {
  if (/^(.)\1+$/.test(d)) return false;
  const digit = (chars, weights) => {
    const m = chars.reduce((s, c, i) => s + (c.charCodeAt(0) - 48) * weights[i], 0) % 11;
    return m < 2 ? 0 : 11 - m;
  };
  const c = [...d];
  if (/^\d{11}$/.test(d)) {
    return digit(c.slice(0, 9), [10, 9, 8, 7, 6, 5, 4, 3, 2]) === +c[9]
      && digit(c.slice(0, 10), [11, 10, 9, 8, 7, 6, 5, 4, 3, 2]) === +c[10];
  }
  if (/^[0-9A-Z]{12}\d{2}$/.test(d)) {
    return digit(c.slice(0, 12), [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]) === +c[12]
      && digit(c.slice(0, 13), [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]) === +c[13];
  }
  return false;
}
