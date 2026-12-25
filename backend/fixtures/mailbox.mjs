import { mailer } from '../mail.mjs';

if (process.env.NODE_ENV !== 'test' || !process.send) throw new Error('Test mailbox requires IPC');
let count = 0;
mailer.configured = true;
mailer.send = async (recipient, purpose, code) => {
  if (++count === Number(process.env.FAIL_DELIVERY)) throw new Error('Simulated SMTP error');
  process.send({ recipient, purpose, code });
};
