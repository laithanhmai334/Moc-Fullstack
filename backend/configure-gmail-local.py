"""Configure local Gmail delivery after verifying the supplied app password."""

import getpass
import os
from pathlib import Path
import re
import smtplib
import ssl
import tempfile


def main():
    path = Path(__file__).with_name(".env.local")
    original = path.read_bytes()
    email = input("Gmail sender address: ").strip()
    if not re.fullmatch(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+", email):
        raise SystemExit("Invalid sender address.")
    password = getpass.getpass("Google app password (hidden): ").replace(" ", "")
    if not re.fullmatch(r"[A-Za-z0-9]{16}", password):
        raise SystemExit("Enter the 16-character Google app password.")
    with smtplib.SMTP("smtp.gmail.com", 587, timeout=15) as smtp:
        smtp.starttls(context=ssl.create_default_context())
        smtp.login(email, password)

    settings = {
        "MOC_LOCAL_MAILPIT": "false",
        "SMTP_HOST": "smtp.gmail.com",
        "SMTP_PORT": "587",
        "SMTP_USERNAME": email,
        "SMTP_PASSWORD": password,
        "PASSWORD_RESET_FROM": email,
        "spring.mail.properties.mail.smtp.auth": "true",
        "spring.mail.properties.mail.smtp.starttls.enable": "true",
        "spring.mail.properties.mail.smtp.starttls.required": "true",
    }
    newline = "\r\n" if b"\r\n" in original else "\n"
    lines = [line for line in original.decode("utf-8-sig").splitlines()
             if line.partition("=")[0].strip() not in settings]
    lines.extend(f"{key}={value}" for key, value in settings.items())
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        temp_path = Path(temp.name)
    try:
        temp_path.write_bytes((newline.join(lines) + newline).encode("utf-8"))
        os.replace(temp_path, path)
    finally:
        temp_path.unlink(missing_ok=True)
    print("Gmail SMTP verified and saved. Restart the backend to apply.")


if __name__ == "__main__":
    main()
