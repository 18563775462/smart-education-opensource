#!/usr/bin/env python3
"""Add non-secret validation evidence and refresh small operator bundle/checksums."""
import importlib.util
import json
from pathlib import Path
import tarfile

HERE = Path(__file__).resolve().parent


def main():
    spec = importlib.util.spec_from_file_location('exporter', HERE / 'export-release.py')
    exporter = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(exporter)
    target = HERE / 'release/education-20261026-linux-amd64'
    assert target.is_dir() and not target.is_symlink()
    smoke = json.loads((HERE / 'container-smoke-result.json').read_text())
    assert smoke['status'] == 'PASS'
    validation = {'platform': 'linux/amd64', 'backendJava25Build': 'PASS',
                  'frontendProductionBuild': 'PASS', 'frontendTests': {'passed': 85},
                  'frontendTypecheck': 'PASS', 'proxySyntheticTests': {'passed': 43, 'platform': 'linux/arm64'},
                  'amd64NginxReadOnlyRootlessSyntax': 'PASS', 'deploymentSecurityTests': {'passed': 23},
                  'monitorDisabledTests': {'passed': 2}, 'containerSmoke': smoke,
                  'dockerSaveArchiveValidation': {'status': 'PASS', 'imageCount': 8},
                  'secretsIncluded': False, 'businessRowsIncluded': False,
                  'targetUbuntuServerTested': False, 'releaseAcceptance': 'NOT_VERIFIED'}
    rerank = HERE / 'reranker-smoke-result.json'
    if rerank.exists():
        validation['rerankerContainerSmoke'] = json.loads(rerank.read_text())
    (target / 'VALIDATION.json').write_text(json.dumps(validation, indent=2, ensure_ascii=False) + '\n')
    with tarfile.open(target / 'deployment.tar.gz', 'w:gz') as package:
        exporter.add_deployment_assets(package)
        package.add(target / 'VALIDATION.json', arcname='education/VALIDATION.json')
    files = sorted(p for p in target.iterdir() if p.is_file() and p.name != 'SHA256SUMS')
    (target / 'SHA256SUMS').write_text(''.join(f'{exporter.digest(p)}  {p.name}\n' for p in files))
    print('Deployment assets, validation evidence and SHA256SUMS finalized.')


if __name__ == '__main__':
    main()
