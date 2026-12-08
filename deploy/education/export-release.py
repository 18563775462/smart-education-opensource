#!/usr/bin/env python3
"""Export checked amd64 images + non-secret operator assets + fixed weights."""
import argparse
import gzip
import hashlib
import importlib.util
import json
from pathlib import Path
import shutil
import subprocess
import tarfile
from datetime import datetime, timezone

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
ASSETS = ['README.md', '.env.example', 'compose.yaml', 'paddleocr.compose.yaml', 'postgres-init.sh', 'nginx.conf',
          'init-secrets.py', 'configure-edge.py', 'README-agent-container.md', 'frontend.md']


def add_deployment_assets(package):
    sources = {name: HERE / name for name in ASSETS}
    for migration in ('education_agent_approval.sql', 'education_agent_context_summary.sql'):
        sources[migration] = ROOT / 'sql/mysql' / migration
    for name, source in sources.items():
        assert source.is_file() and not source.is_symlink()
        package.add(source, arcname='education/' + name)


def digest(path):
    value = hashlib.sha256()
    with path.open('rb') as source:
        while chunk := source.read(1024 * 1024):
            value.update(chunk)
    return value.hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--tag', default='20261026')
    parser.add_argument('--without-weights', action='store_true')
    parser.add_argument('--refresh', action='store_true', help='Refresh only this generated release, never deployment secrets/data')
    args = parser.parse_args()
    target = HERE / 'release' / ('education-' + args.tag + '-linux-amd64')
    target.mkdir(parents=True, exist_ok=args.refresh)
    assert not target.is_symlink()
    images = [f'education-{component}:{args.tag}' for component in ['server', 'frontend', 'agent-v2', 'reranker']]
    images += ['mysql:9.6.0', 'redis:7.4-alpine', 'postgres:16.14-alpine', 'qdrant/qdrant:v1.19.0']
    metadata = []
    for name in images:
        data = json.loads(subprocess.check_output(['docker', 'image', 'inspect', '--platform', 'linux/amd64', name]))[0]
        assert data['Architecture'] == 'amd64' and data['Os'] == 'linux', name
        metadata.append({'tag': name, 'id': data['Id'], 'digests': data.get('RepoDigests', []), 'architecture': data['Architecture']})
    archive = target / 'images-linux-amd64.tar.gz'
    process = subprocess.Popen(['docker', 'image', 'save', '--platform', 'linux/amd64', *images], stdout=subprocess.PIPE)
    partial = target / 'images-linux-amd64.tar.gz.partial'
    with gzip.open(partial, 'wb', compresslevel=1) as output:
        shutil.copyfileobj(process.stdout, output, length=1024 * 1024)
    if process.wait() != 0:
        raise RuntimeError('docker save failed; do not deploy incomplete output')
    partial.replace(archive)
    with tarfile.open(target / 'deployment.tar.gz', 'w:gz') as package:
        add_deployment_assets(package)
    if not args.without_weights:
        spec = importlib.util.spec_from_file_location('snapshot', ROOT / 'rag-reranker/reranker_service/snapshot.py')
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        model = ROOT / 'rag-reranker/models/bge-reranker-v2-m3'
        manifest = json.loads((ROOT / 'rag-reranker/model-manifest.json').read_text())
        module.verify_snapshot(model, manifest)
        if not (args.refresh and (target / 'reranker-model.tar.gz').is_file()):
            with tarfile.open(target / 'reranker-model.tar.gz', 'w:gz', compresslevel=1) as package:
                for item in manifest['files']:
                    package.add(model / item['name'], arcname='models/bge-reranker-v2-m3/' + item['name'])
                package.add(ROOT / 'rag-reranker/model-manifest.json', arcname='model-manifest.json')
    (target / 'images.json').write_text(json.dumps({'createdAt': datetime.now(timezone.utc).isoformat(),
        'images': metadata, 'databaseIncluded': False, 'secretsIncluded': False,
        'releaseAcceptance': 'NOT_VERIFIED'}, indent=2) + '\n')
    files = sorted(p for p in target.iterdir() if p.is_file() and p.name != 'SHA256SUMS')
    (target / 'SHA256SUMS').write_text(''.join(f'{digest(p)}  {p.name}\n' for p in files))
    print(str(target))


if __name__ == '__main__':
    main()
