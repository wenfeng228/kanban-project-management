"""Create persistent, ignored credentials for the local single-owner demo."""

from pathlib import Path
import base64
import os
import secrets
import subprocess

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".local"
ENV = LOCAL / "demo.env"


def main():
    os.umask(0o077)
    if LOCAL.is_symlink() or ENV.is_symlink():
        raise RuntimeError("unsafe local configuration path")
    LOCAL.mkdir(mode=0o700, exist_ok=True)
    if ENV.exists():
        if not ENV.is_file():
            raise RuntimeError("unsafe local configuration path")
        print("Using existing .local/demo.env")
        return
    volume = subprocess.run(
        ["docker", "volume", "inspect", "kanban-demo_mysql_data"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    if volume.returncode == 0:
        raise RuntimeError("existing Kanban demo data requires its original .local/demo.env; data preserved")
    values = {
        "DB_HOST": "database",
        "DB_PORT": "3306",
        "DB_NAME": "kanban",
        "DB_RUNTIME_USER": "kanban_runtime",
        "DB_RUNTIME_PASSWORD": secrets.token_urlsafe(32),
        "DB_MIGRATION_USER": "kanban_migration",
        "DB_MIGRATION_PASSWORD": secrets.token_urlsafe(32),
        "MYSQL_ROOT_PASSWORD": secrets.token_urlsafe(32),
        "JWT_SECRET": base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
        "SERVER_ADDRESS": "0.0.0.0",
        "SERVER_PORT": "8080",
        "CORS_ALLOWED_ORIGIN": "http://127.0.0.1:3000",
    }
    with ENV.open("x") as output:
        for key, value in values.items():
            output.write(f"{key}={value}\n")
    print("Created private .local/demo.env")


if __name__ == "__main__":
    main()
