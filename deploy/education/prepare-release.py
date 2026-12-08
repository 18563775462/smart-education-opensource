#!/usr/bin/env python3
"""Build a minimal context; never ship local config, .env, venv or DB rows."""
import argparse
import copy
import hashlib
import json
from pathlib import Path
import re
import shutil
import tempfile
import time
import zipfile

import yaml

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent


class SpringYamlLoader(yaml.SafeLoader):
    """Spring/SnakeYAML uses YAML 1.2: `on`/`off` are strings, not booleans."""
    yaml_implicit_resolvers = copy.deepcopy(yaml.SafeLoader.yaml_implicit_resolvers)


for resolver_key, resolvers in SpringYamlLoader.yaml_implicit_resolvers.items():
    SpringYamlLoader.yaml_implicit_resolvers[resolver_key] = [
        item for item in resolvers if item[0] != 'tag:yaml.org,2002:bool']
SpringYamlLoader.add_implicit_resolver('tag:yaml.org,2002:bool',
    re.compile(r'^(?:true|True|TRUE|false|False|FALSE)$'), list('tTfF'))


def merge(target, source):
    for key, value in (source or {}).items():
        if isinstance(value, dict) and isinstance(target.get(key), dict):
            merge(target[key], value)
        else:
            target[key] = copy.deepcopy(value)


def config(name):
    result = {}
    for document in yaml.load_all((ROOT / 'yudao-server/src/main/resources' / name).read_text(), Loader=SpringYamlLoader):
        merge(result, document)
    return result


def clean_base():
    base = config('application.yaml')
    # Whitelist non-secret framework configuration, not a blacklist over local.yml.
    allowed = ['spring', 'mybatis-plus', 'mybatis-plus-join', 'easy-trans', 'aj',
               'yudao', 'debug']
    result = {key: base[key] for key in allowed if key in base}
    spring = result['spring']
    spring.pop('profiles', None)
    # A developer's optional external import must never become release config.
    spring.pop('config', None)
    spring.pop('kafka', None)
    spring['autoconfigure'] = config('application-local.yaml')['spring']['autoconfigure']
    spring['ai']['mcp'] = {'server': {'enabled': False},
                           'client': {'enabled': False, 'annotation-scanner': {'enabled': False}}}
    spring['ai']['vectorstore'] = {'qdrant': spring['ai']['vectorstore']['qdrant']}
    spring['ai']['ollama']['init'] = {'pull-model-strategy': 'never'}
    # These auto-configured clients are not used by Agent V2. Harmless sentinel
    # values allow Spring bean validation; the real model/key stays in Java DB.
    for vendor, settings in spring['ai'].items():
        if isinstance(settings, dict) and 'api-key' in settings:
            settings['api-key'] = 'disabled-until-configured'
    spring['ai']['google']['genai']['api-key'] = 'disabled-until-configured'
    result['mybatis-plus']['encryptor']['password'] = '${MYBATIS_ENCRYPTOR_PASSWORD}'
    yudao = result['yudao']
    for key in list(yudao):
        if key not in {'hrm', 'ai', 'info', 'web', 'xss', 'security', 'websocket',
                       'swagger', 'codegen', 'tenant', 'sms-code', 'api-encrypt'}:
            del yudao[key]
    yudao['ai'] = {'education-agent-v2': yudao['ai']['education-agent-v2']}
    # Disabled endpoint encryption must not retain example symmetric keys.
    yudao['api-encrypt'] = {'enable': False}
    yudao['sms-code']['begin-code'] = 1000
    yudao['sms-code']['end-code'] = 9999
    yudao['codegen']['db-schemas'] = '${MYSQL_DATABASE:education}'
    yudao['codegen']['import-enable'] = False
    result['aj']['captcha']['req-frequency-limit-enable'] = True
    return yaml.safe_dump(result, allow_unicode=True, sort_keys=False).encode()


def sanitized_jar(source, destination):
    base = clean_base()
    profiles = []
    with zipfile.ZipFile(source) as original, zipfile.ZipFile(destination, 'w') as output:
        for entry in original.infolist():
            if re.fullmatch(r'BOOT-INF/classes/application[^/]*\.(yaml|yml|properties)', entry.filename):
                profiles.append(entry.filename)
                continue
            output.writestr(entry, original.read(entry))
        output.writestr('BOOT-INF/classes/application.yaml', base)
        output.writestr('BOOT-INF/classes/application-container.yaml', (HERE / 'application-container.yaml').read_bytes())
    with zipfile.ZipFile(destination) as jar:
        names = [n for n in jar.namelist() if re.fullmatch(r'BOOT-INF/classes/application[^/]*\.(yaml|yml|properties)', n)]
        assert set(names) == {'BOOT-INF/classes/application.yaml', 'BOOT-INF/classes/application-container.yaml'}
        for name in names:
            text = jar.read(name).decode()
            assert '/Users/' not in text and 'ruoyi-vue-pro?' not in text
    return profiles


def copy_tree(source, target):
    if source.is_symlink():
        raise ValueError('Source root symlinks must not enter a release')
    for path in source.rglob('*'):
        if path.is_symlink():
            raise ValueError('Source symlinks must not enter a release')
        relative = path.relative_to(source)
        skill = relative.parent == Path('education_agent_v2/skills') and path.suffix == '.md'
        if path.is_file() and (path.suffix == '.py' or skill):
            destination = target / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, destination)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--jar', type=Path, default=ROOT / 'yudao-server/target/yudao-server.jar')
    args = parser.parse_args()
    # Do not merge contexts: deleted files or stale .env files must never survive.
    stage = Path(tempfile.mkdtemp(prefix='staging-', dir=HERE))
    profiles = sanitized_jar(args.jar, stage / 'server.jar')
    for folder in ['agent-src', 'reranker-src']:
        (stage / folder).mkdir(exist_ok=True)
    for name in ['pyproject.toml', 'README.md']:
        shutil.copy2(ROOT / 'agent-v2' / name, stage / 'agent-src' / name)
    copy_tree(ROOT / 'agent-v2/src', stage / 'agent-src/src')
    copy_tree(ROOT / 'rag-reranker/reranker_service', stage / 'reranker-src/reranker_service')
    shutil.copy2(ROOT / 'rag-reranker/model-manifest.json', stage / 'reranker-src/model-manifest.json')
    for prefix, target in [('agent', 'agent-src'), ('reranker', 'reranker-src')]:
        shutil.copy2(HERE / f'{prefix}-requirements.in', stage / target / 'requirements-container.in')
        lock = HERE / f'{prefix}-requirements-linux-amd64-py313.lock'
        if lock.exists():
            shutil.copy2(lock, stage / target / 'requirements-container.lock')
    shutil.copy2(HERE / 'nginx.conf', stage / 'nginx.conf')
    for path in stage.rglob('*'):
        if path.is_symlink() or path.name.startswith('.env'):
            raise ValueError('Unsafe release context')
    current = HERE / 'staging'
    if current.exists():
        current.rename(HERE / f'staging-archive-{time.time_ns()}')
    stage.rename(current)
    stage = current
    print(json.dumps({'jar': str(stage / 'server.jar'), 'sha256': hashlib.sha256((stage / 'server.jar').read_bytes()).hexdigest(),
                      'removedSourceProfiles': profiles, 'secretsIncluded': False}, indent=2))


if __name__ == '__main__':
    main()
