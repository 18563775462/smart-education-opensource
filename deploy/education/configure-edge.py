#!/usr/bin/env python3
"""Generate canonical forwarding headers, without trusting visitor headers."""
from pathlib import Path
import re
from urllib.parse import urlsplit

HERE = Path(__file__).resolve().parent


def render(origin, template):
    if any(ord(char) < 32 or ord(char) == 127 for char in origin) or '?' in origin or '#' in origin:
        raise ValueError('PUBLIC_ORIGIN must not contain control characters/query/fragment')
    url = urlsplit(origin.strip())
    if (url.scheme != 'https' or url.username is not None or url.password is not None or url.query or url.fragment
            or url.path not in ('', '/') or not url.hostname or url.netloc.endswith(':')
            or not re.fullmatch(r'[A-Za-z0-9.-]+', url.hostname)):
        raise ValueError('PUBLIC_ORIGIN must be an HTTPS DNS/IPv4 origin, without credentials/path/query')
    port = 443 if url.port is None else url.port
    if not 1 <= port <= 65535:
        raise ValueError('Invalid public port')
    host = url.hostname.lower() + (f':{port}' if port != 443 else '')
    pairs = {'proxy_set_header Host $host;': f'proxy_set_header Host {host};',
             'proxy_set_header X-Forwarded-Host $host;': f'proxy_set_header X-Forwarded-Host {host};',
             'proxy_set_header X-Forwarded-Proto $scheme;': 'proxy_set_header X-Forwarded-Proto https;',
             'proxy_set_header X-Forwarded-Port $server_port;': f'proxy_set_header X-Forwarded-Port {port};'}
    for before, after in pairs.items():
        if template.count(before) != 2:
            raise ValueError('Proxy template changed; review both API and WS header sets')
        template = template.replace(before, after)
    return template


def main():
    values = [line.split('=', 1)[1].strip().strip('\"\'') for line in (HERE / '.env').read_text().splitlines()
              if line.startswith('PUBLIC_ORIGIN=')]
    if len(values) != 1:
        raise SystemExit('Set exactly one PUBLIC_ORIGIN in .env')
    output = render(values[0], (HERE / 'nginx.conf').read_text())
    (HERE / 'nginx-runtime.conf').write_text(output)
    print('Canonical HTTPS proxy configuration generated. Regenerate after changing PUBLIC_ORIGIN.')


if __name__ == '__main__':
    main()
