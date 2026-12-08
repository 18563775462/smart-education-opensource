#!/usr/bin/env python3
"""Run on Ubuntu as sudo python3 init-secrets.py. Never overwrites secrets."""
import argparse
import getpass
import os
from pathlib import Path
import re
import secrets
import stat
import sys
from urllib.parse import quote

ROOT = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--new-database', action='store_true', help='Only for a fresh DB, not an imported encrypted database')
    args = parser.parse_args()
    if sys.platform != 'linux' or os.geteuid() != 0:
        raise SystemExit('Run on the Ubuntu server with sudo; UID 10001 file ownership is required.')
    directory = ROOT / 'secrets'
    if directory.is_symlink():
        raise SystemExit('secrets/ must not be a symbolic link')
    directory.mkdir(mode=0o700, exist_ok=True)
    os.chmod(directory, 0o700)
    java = directory / 'java'
    if java.is_symlink():
        raise SystemExit('secrets/java must not be a symbolic link')
    java.mkdir(mode=0o755, exist_ok=True)
    os.chmod(java, 0o755)

    def put(name, value, private=False):
        path = directory / name
        if path.exists() or path.is_symlink():
            info = path.lstat()
            if (not stat.S_ISREG(info.st_mode) or info.st_uid != (10001 if private else 0)
                    or stat.S_IMODE(info.st_mode) & (0o077 if private else 0o222)):
                raise SystemExit('Existing secret has unsafe ownership/type/mode: ' + name)
            value = path.read_text().strip()
            if not value or '\n' in value or '\r' in value:
                raise SystemExit('Existing secret is empty or multiline: ' + name)
            return value
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        with os.fdopen(fd, 'w') as output:
            output.write(value + '\n')
        os.chown(path, 10001 if private else 0, 10001 if private else 0)
        # Non-private files are only readable by containers that mount them;
        # their host parent remains 0700. Namespace/DSN must stay owner-only.
        os.chmod(path, 0o600 if private else 0o444)
        return value

    mysql = put('mysql-password', secrets.token_hex(32))
    redis = put('redis-password', secrets.token_hex(32))
    put('mysql-root-password', secrets.token_hex(32))
    put('postgres-password', secrets.token_hex(32))
    pg = put('postgres-agent-password', secrets.token_hex(32))
    put('agent-namespace', secrets.token_hex(48), private=True)
    runtime_key = put('java/education.agent.runtime-key', secrets.token_hex(32), private=True)
    if re.fullmatch(r'[0-9a-f]{64}', runtime_key) is None:
        raise SystemExit('Existing Agent runtime key has an invalid format')
    put('agent-checkpoint-url', f'postgresql://education_agent:{quote(pg, safe="")}@postgres:5432/education_agent?sslmode=disable', private=True)
    put('reranker-token', secrets.token_hex(32), private=True)
    for role in ['master', 'slave']:
        put(f'java/spring.datasource.dynamic.datasource.{role}.password', mysql)
    put('java/spring.data.redis.password', redis)
    keypath = java / 'MYBATIS_ENCRYPTOR_PASSWORD'
    if not keypath.exists():
        key = secrets.token_urlsafe(24) if args.new_database else getpass.getpass('输入原数据库使用的 MyBatis 加密密钥（保留原值，回车不显示）: ').strip()
        if not key or '\n' in key or '\r' in key:
            raise SystemExit('Missing encryption key. Secrets already generated are preserved; run again to complete setup.')
        put('java/MYBATIS_ENCRYPTOR_PASSWORD', key)
    else:
        put('java/MYBATIS_ENCRYPTOR_PASSWORD', '')
    print('Secrets ready. No password values were printed. Keep secrets/ private and back it up securely.')


if __name__ == '__main__':
    main()
