import os
import smtplib
import unittest
from unittest.mock import patch

from mail import send_mail


@patch.dict(os.environ, {
    'SMTP_HOST': 'smtp.example.test', 'SMTP_PORT': '465', 'SMTP_SECURITY': 'ssl',
    'SMTP_FROM': 'app@example.test', 'SMTP_USERNAME': 'app@example.test', 'SMTP_PASSWORD': 'test',
})
class MailTests(unittest.TestCase):
    @patch('mail.smtplib.SMTP_SSL')
    def test_registration(self, smtp):
        client = smtp.return_value
        client.quit.side_effect = smtplib.SMTPServerDisconnected()
        send_mail('person@example.test', 'verify', '123456')
        client.login.assert_called_once_with('app@example.test', 'test')
        message = client.send_message.call_args.args[0]
        self.assertEqual(client.send_message.call_args.kwargs['to_addrs'], ['person@example.test'])
        self.assertEqual(message['From'].addresses[0].addr_spec, 'app@example.test')
        self.assertTrue(message['Date'])
        self.assertTrue(message['Message-ID'].endswith('@example.test>'))
        self.assertIn('регистрации', message['Subject'])
        self.assertIn('123456', message.get_content())
        self.assertNotIn('123456', message['Subject'])
        client.close.assert_called_once()

    @patch('mail.smtplib.SMTP')
    def test_reset(self, smtp):
        os.environ.update(SMTP_SECURITY='starttls', SMTP_PORT='587')
        send_mail('person@example.test', 'reset', '654321')
        client = smtp.return_value
        self.assertEqual([call[0] for call in client.method_calls], ['starttls', 'login', 'send_message', 'quit'])
        message = client.send_message.call_args.args[0]
        self.assertIn('сброса пароля', message['Subject'])
        self.assertIn('654321', message.get_content())

    def test_plaintext_rejected(self):
        os.environ['SMTP_SECURITY'] = 'none'
        with self.assertRaises(ValueError):
            send_mail('person@example.test', 'verify', '123456')
