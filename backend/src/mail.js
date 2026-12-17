import nodemailer from 'nodemailer';
import { config } from './config.js';
import { fail } from './http.js';

const transport = config.smtpUrl ? nodemailer.createTransport(config.smtpUrl) : null;

export function ensureMail() {
  if (!transport && config.production) fail(503, 'A recuperação de senha está indisponível no momento.', 'mail_unavailable');
}
export async function sendMail(to, subject, text) {
  if (!transport) {
    console.log(`\n[desenvolvimento] E-mail não enviado (SMTP_URL vazio)\nPara: ${to}\nAssunto: ${subject}\n${text}\n`);
    return;
  }
  await transport.sendMail({ from: config.mailFrom, to, subject, text });
}
