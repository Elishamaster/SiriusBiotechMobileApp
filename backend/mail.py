"""Direct SMTP delivery adapted from the Sirius backend's app/core/mail.py."""
from email.headerregistry import Address
from email.message import EmailMessage
from email.utils import formatdate, make_msgid, parseaddr
import json
import os
import smtplib
import ssl
import sys


def send_mail(recipient, purpose, code=None):
    env = os.environ
    security = env.get("SMTP_SECURITY", "ssl").lower()
    if security not in ("ssl", "starttls"):
        raise ValueError("TLS is required")
    host = env["SMTP_HOST"]
    port = int(env.get("SMTP_PORT") or (465 if security == "ssl" else 587))
    message = EmailMessage()
    name, sender = parseaddr(env["SMTP_FROM"])
    message["From"] = Address(name or "Sirius.Biotech", addr_spec=sender)
    message["Date"] = formatdate(usegmt=True)
    message["Message-ID"] = make_msgid(domain=message["From"].addresses[0].domain)
    message["To"] = Address(addr_spec=recipient)
    if purpose == "test":
        message["Subject"] = "Проверка почты Sirius.Biotech"
        message.set_content(
            "Это тестовое письмо с сервера Sirius.Biotech. Если вы его получили, "
            "доставка почты работает. Никаких действий не требуется."
        )
    else:
        action = {"verify": "подтверждения регистрации", "reset": "сброса пароля"}[purpose]
        message["Subject"] = f"Код {action} в Sirius.Biotech"
        message.set_content(
            f"Ваш код для {action}: {code}\n\n"
            "Код действует 10 минут и используется один раз. Никому его не сообщайте.\n"
            "Если вы не запрашивали код, проигнорируйте это письмо."
        )

    context = ssl.create_default_context()
    if security == "ssl":
        client = smtplib.SMTP_SSL(host, port, timeout=10, context=context)
    else:
        client = smtplib.SMTP(host, port, timeout=10)
    try:
        if security == "starttls":
            client.starttls(context=context)
        if env.get("SMTP_USERNAME"):
            client.login(env["SMTP_USERNAME"], env["SMTP_PASSWORD"])
        client.send_message(message, to_addrs=[recipient])
    finally:
        # DATA acceptance is final even if the server disconnects during QUIT.
        try:
            client.quit()
        except (OSError, smtplib.SMTPException):
            client.close()


if __name__ == "__main__":
    try:
        send_mail(**json.load(sys.stdin))
    except Exception as exc:
        print(type(exc).__name__, getattr(exc, "smtp_code", ""), file=sys.stderr)
        sys.exit(1)
