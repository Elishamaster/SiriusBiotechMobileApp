import { runPython } from './python.mjs';

const smtp = Object.fromEntries(Object.entries(process.env).filter(([key]) => key.startsWith('SMTP_')));
export const mailer = { configured: Boolean(smtp.SMTP_HOST && smtp.SMTP_FROM), send: sendMail };

function sendMail(recipient, purpose, code) {
  return new Promise((resolve, reject) => {
    const child = runPython('mail.py', smtp);
    const timer = setTimeout(() => child.kill(), 25000);
    let diagnostic = '';
    child.stderr.on('data', chunk => { diagnostic += chunk.toString().slice(0, 100); });
    child.stdin.on('error', reject);
    child.once('error', reject);
    child.once('close', status => {
      clearTimeout(timer);
      if (status === 0) return resolve();
      const safe = diagnostic.trim();
      reject(new Error(/^\w+( \d{3})?$/.test(safe) ? safe : 'SMTP delivery failed'));
    });
    child.stdin.end(JSON.stringify({ recipient, purpose, code }));
  });
}
