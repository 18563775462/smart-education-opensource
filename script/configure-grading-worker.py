"""Configure a stable local service key without printing it or changing model/OCR keys."""

import json
import os
from pathlib import Path
import secrets
import stat
import tempfile

root = Path(__file__).resolve().parents[1]
private = root / '.local/education'
private.mkdir(parents=True, exist_ok=True, mode=0o700)
key_path = private / 'grading-worker-key'
java_path = private / 'application-private.yaml'
agent_path = root / 'agent-v2/.env'


def read_private(path):
    if not path.exists() and not path.is_symlink():
        return ''
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or stat.S_IMODE(info.st_mode) & 0o077:
        raise RuntimeError(f'Private file is missing safe ownership/permissions: {path.name}')
    return path.read_text()


def write_private(path, text):
    with tempfile.NamedTemporaryFile(mode='w', dir=path.parent, delete=False) as stream:
        os.fchmod(stream.fileno(), 0o600)
        stream.write(text)
        temporary = stream.name
    os.replace(temporary, path)


java = read_private(java_path)
agent = read_private(agent_path)
key = read_private(key_path).strip()
if not key:
    key = secrets.token_urlsafe(48)
    write_private(key_path, key + '\n')
if not 32 <= len(key) <= 128 or not key.isascii() or any(char.isspace() for char in key):
    raise RuntimeError('Existing grading service key is invalid; it was not replaced')
property_name = 'education.grading.worker-key:'
entry = property_name + ' ' + json.dumps(key)
existing = [line for line in java.splitlines() if line.startswith(property_name)]
if existing and existing != [entry]:
    raise RuntimeError('Existing Java worker key differs; explicit rotation is required')
if not existing:
    write_private(java_path, java.rstrip() + '\n' + entry + '\n')
lines = [line for line in agent.splitlines() if not line.startswith('AGENT_V2_GRADING_WORKER_KEY_FILE=')]
lines.append('AGENT_V2_GRADING_WORKER_KEY_FILE=' + str(key_path))
write_private(agent_path, '\n'.join(lines) + '\n')
print('Configured local worker delegation. Secret stays in ignored files; restart Java to load it.')
