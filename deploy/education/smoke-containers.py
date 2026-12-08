#!/usr/bin/env python3
"""Isolated amd64 startup smoke. Copies SCHEMA ONLY, never business rows.

Uses unique disposable Docker resources, no published ports, no paid model calls.
Does not mutate the source DB. Requires local MySQL client and PyYAML.
"""
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
import uuid

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent


def run(command, **kwargs):
    return subprocess.run(command, check=True, capture_output=True, **kwargs).stdout


def main():
    spec = importlib.util.spec_from_file_location('prepare', HERE / 'prepare-release.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    source = module.config('application-local.yaml')['spring']['datasource']['dynamic']['datasource']['master']
    # Parse only the known local URI; never accept a remote source implicitly.
    import re
    match = re.match(r'jdbc:mysql://127\.0\.0\.1:3306/([^?]+)', source['url'])
    if not match:
        raise RuntimeError('Schema smoke only accepts the known loopback source')
    schema = match[1]
    source_env = dict(os.environ, MYSQL_PWD=str(source['password']))
    ddl = run(['mysqldump', '--no-defaults', '--no-login-paths', '-h', '127.0.0.1', '-P', '3306',
               '-u', str(source['username']), '--no-data', '--skip-triggers', '--set-gtid-purged=OFF',
               '--no-tablespaces', schema], env=source_env)
    # DDL can carry definers; this fixture never imports account/system grants.
    assert b'INSERT INTO' not in ddl and b'CREATE USER' not in ddl
    prefix = 'education-package-smoke-' + uuid.uuid4().hex[:8]
    network = prefix + '-network'
    volume = prefix + '-secrets'
    containers = []
    evidence = {'platform': 'linux/amd64', 'sourceDataCopied': False, 'paidModelCalls': 0, 'checks': {}}

    def start(service, image, options=(), command=()):
        name = prefix + '-' + service
        run(['docker', 'run', '-d', '--platform', 'linux/amd64', '--name', name,
             '--network', network, '--network-alias', service, *options, image, *command])
        containers.append(name)
        return name

    def wait_exec(container, command, attempts=90):
        for _ in range(attempts):
            result = subprocess.run(['docker', 'exec', container, *command], capture_output=True)
            if result.returncode == 0:
                return result.stdout
            state = json.loads(run(['docker', 'inspect', container]))[0]['State']
            if not state['Running']:
                raise RuntimeError('Fixture exited: ' + container)
            time.sleep(2)
        raise RuntimeError('Fixture did not become ready: ' + container)

    try:
        run(['docker', 'network', 'create', network])
        run(['docker', 'volume', 'create', volume])
        init = '''import os,secrets,pathlib
p=pathlib.Path('/secrets'); (p/'java').mkdir()
for name,value in {'agent-namespace':secrets.token_hex(48),'agent-checkpoint-url':'postgresql://education_agent:fixture-only@postgres:5432/education_agent?sslmode=disable','reranker-token':secrets.token_hex(32),'java/education.agent.runtime-key':secrets.token_hex(32),'java/MYBATIS_ENCRYPTOR_PASSWORD':secrets.token_hex(16),'java/spring.datasource.dynamic.datasource.master.password':'fixture-only','java/spring.datasource.dynamic.datasource.slave.password':'fixture-only'}.items():
 f=p/name;f.write_text(value);os.chown(f,10001,10001);os.chmod(f,0o600)
'''
        run(['docker', 'run', '--rm', '--platform', 'linux/amd64', '--user', '0:0',
             '-v', volume + ':/secrets', '--entrypoint', 'python', 'education-agent-v2:20261026', '-c', init])
        mysql = start('mysql', 'mysql:9.6.0', ['-e', 'MYSQL_ALLOW_EMPTY_PASSWORD=yes', '-e', 'MYSQL_DATABASE=education',
                      '-e', 'MYSQL_USER=education', '-e', 'MYSQL_PASSWORD=fixture-only'],
                      ['--lower-case-table-names=1'])
        redis = start('redis', 'redis:7.4-alpine')
        pg = start('postgres', 'postgres:16.14-alpine', ['-e', 'POSTGRES_HOST_AUTH_METHOD=trust'])
        start('qdrant', 'qdrant/qdrant:v1.19.0')
        wait_exec(mysql, ['mysqladmin', 'ping', '-h', '127.0.0.1', '--silent'])
        # Wait for TCP init completion, not the temporary unix-socket init server.
        wait_exec(mysql, ['mysql', '-h', '127.0.0.1', '-u', 'root', '-e', 'SELECT 1'])
        result = subprocess.run(['docker', 'exec', '-i', mysql, 'mysql', '-u', 'root', 'education'], input=ddl, capture_output=True)
        if result.returncode:
            raise RuntimeError('Schema-only fixture import failed')
        # Flowable metadata is application-owned bootstrap data, absent from a
        # no-data dump. Recreate its EMPTY fixture tables through its own engine
        # instead of copying any source table rows or inventing schema versions.
        tables = run(['docker', 'exec', mysql, 'mysql', '-u', 'root', '-NBe',
                      'SHOW TABLES', 'education']).decode().splitlines()
        framework_tables = [name for name in tables if name.lower().startswith(('act_', 'flw_'))]
        if any(not re.fullmatch(r'[A-Za-z0-9_]+', name) for name in framework_tables):
            raise RuntimeError('Unexpected fixture framework table identifier')
        if framework_tables:
            statement = 'SET FOREIGN_KEY_CHECKS=0; DROP TABLE ' + ','.join('`' + name + '`' for name in framework_tables) + '; SET FOREIGN_KEY_CHECKS=1;'
            run(['docker', 'exec', mysql, 'mysql', '-u', 'root', '-e', statement, 'education'])
        evidence['checks']['schemaOnlyImport'] = True
        wait_exec(pg, ['pg_isready', '-U', 'postgres'])
        sql = b"CREATE ROLE education_agent LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD 'fixture-only'; CREATE DATABASE education_agent OWNER education_agent;"
        run(['docker', 'exec', '-i', pg, 'psql', '-U', 'postgres', '-v', 'ON_ERROR_STOP=1'], input=sql)
        server = start('server', 'education-server:20261026', ['--memory', '2g', '-v', volume + ':/run/secrets:ro',
            '-e', 'PUBLIC_ORIGIN=https://fixture.example.invalid', '-e', 'MYSQL_DATABASE=education',
            # Schema-only dump has no Flowable schema.version metadata rows.
            # Initialize these ONLY in this disposable fixture; production stays false.
            '-e', 'FLOWABLE_DATABASE_SCHEMA_UPDATE=true',
            '-e', 'JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=65 -Dfile.encoding=UTF-8'])
        wait_exec(server, ['curl', '-fsS', '--max-time', '3', 'http://127.0.0.1:48080/actuator/health'], attempts=180)
        evidence['checks']['javaContainerHealth'] = True
        denied = wait_exec(server, ['curl', '-s',
                            'http://127.0.0.1:48080/admin-api/system/user/page?pageNo=1&pageSize=10'])
        assert json.loads(denied)['code'] == 401
        evidence['checks']['anonymousApiRejected'] = True
        agent = start('agent-v2', 'education-agent-v2:20261026', ['--memory', '1g', '-v', volume + ':/run/secrets:ro',
            '-e', 'AGENT_V2_PADDLEOCR_ENABLED=false'])
        health = wait_exec(agent, ['python', '-c', 'import urllib.request; print(urllib.request.urlopen("http://127.0.0.1:48090/api/v2/education-agent/health",timeout=3).read().decode())'])
        data = json.loads(health)
        assert data['runtimeConfigurationReady'] and data['checkpointPersistent']
        evidence['checks']['agentPersistentHealth'] = True
        evidence['status'] = 'PASS'
    except Exception as error:
        evidence['status'] = 'FAIL'
        evidence['failureType'] = type(error).__name__
        evidence['failureStage'] = str(error) if isinstance(error, RuntimeError) else 'Inspect private fixture logs'
        for container in containers:
            if container.endswith(('-server', '-agent-v2', '-mysql', '-postgres')):
                output = run(['docker', 'logs', '--tail', '100', container]).decode(errors='replace')
                # Generated fixture credentials only; no user data/keys entered these containers.
                (HERE / (container + '.log')).write_text(output)
    finally:
        for container in reversed(containers):
            subprocess.run(['docker', 'rm', '-f', '-v', container], capture_output=True)
        subprocess.run(['docker', 'volume', 'rm', volume], capture_output=True)
        subprocess.run(['docker', 'network', 'rm', network], capture_output=True)
    print(json.dumps(evidence, indent=2))
    (HERE / 'container-smoke-result.json').write_text(json.dumps(evidence, indent=2) + '\n')
    if evidence['status'] != 'PASS':
        raise SystemExit(1)


if __name__ == '__main__':
    main()
