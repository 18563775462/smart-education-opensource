"""Offline packaging/secret tests. Uses synthetic files only; no DB or Docker."""
import contextlib
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import tarfile
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import quote
import zipfile

import yaml


HERE = Path(__file__).resolve().parent


def load_script(name):
    spec = importlib.util.spec_from_file_location(name.replace('-', '_'), HERE / name)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def synthetic_configs():
    base = {
        'spring': {
            'config': {'import': 'optional:file:./.local/education/application-private.yaml'},
            'profiles': {'active': 'local'},
            'kafka': {'password': 'SOURCE_KAFKA_SECRET'},
            'ai': {
                'mcp': {'client': {'token': 'SOURCE_MCP_SECRET'}},
                'vectorstore': {'qdrant': {'host': 'localhost'},
                                'milvus': {'password': 'SOURCE_VECTOR_SECRET'}},
                'ollama': {'base-url': 'http://localhost:11434'},
                'openai': {'api-key': 'SOURCE_OPENAI_SECRET'},
                'deepseek': {'api-key': 'SOURCE_DEEPSEEK_SECRET'},
                'google': {'genai': {'api-key': 'SOURCE_GOOGLE_SECRET'}},
            },
        },
        'mybatis-plus': {'encryptor': {'password': 'SOURCE_MYBATIS_SECRET'}},
        'aj': {'captcha': {}},
        'yudao': {
            'ai': {'education-agent-v2': {'rag': {'top-k': 20}},
                   'other': {'api-key': 'SOURCE_YUDAO_AI_SECRET'}},
            'sms-code': {'begin-code': 9999, 'end-code': 9999},
            'codegen': {'import-enable': True},
            'api-encrypt': {'enable': True, 'request-key': 'SOURCE_HTTP_SECRET'},
            'unknown-plugin': {'password': 'SOURCE_PLUGIN_SECRET'},
        },
        'discarded': {'password': 'SOURCE_ROOT_SECRET'},
    }
    local = {
        'spring': {
            'autoconfigure': {'exclude': ['example.DisabledAutoConfiguration']},
            'datasource': {'password': 'SOURCE_LOCAL_DB_SECRET'},
        },
        'redis': {'password': 'SOURCE_LOCAL_REDIS_SECRET'},
    }
    return {'application.yaml': base, 'application-local.yaml': local}


class ReleasePrepareTest(unittest.TestCase):
    def setUp(self):
        self.prepare = load_script('prepare-release.py')
        self.temporary = tempfile.TemporaryDirectory(prefix='education-release-test-')
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)

    def test_clean_base_strips_supported_source_secrets_and_local_profiles(self):
        source = synthetic_configs()
        with patch.object(self.prepare, 'config', side_effect=lambda name: copy.deepcopy(source[name])):
            content = self.prepare.clean_base()
        self.assertNotIn(b'SOURCE_', content)
        result = yaml.safe_load(content)
        self.assertNotIn('profiles', result['spring'])
        self.assertNotIn('config', result['spring'])
        self.assertNotIn('kafka', result['spring'])
        mcp = result['spring']['ai']['mcp']
        self.assertFalse(mcp['server']['enabled'])
        self.assertFalse(mcp['client']['enabled'])
        self.assertFalse(mcp['client']['annotation-scanner']['enabled'])
        self.assertEqual({'qdrant'}, set(result['spring']['ai']['vectorstore']))
        self.assertEqual('never', result['spring']['ai']['ollama']['init']['pull-model-strategy'])
        self.assertEqual('${MYBATIS_ENCRYPTOR_PASSWORD}', result['mybatis-plus']['encryptor']['password'])
        self.assertEqual({'enable': False}, result['yudao']['api-encrypt'])
        self.assertFalse(result['yudao']['codegen']['import-enable'])
        self.assertTrue(result['aj']['captcha']['req-frequency-limit-enable'])

    def test_container_disables_monitor_server_and_requires_private_configtree(self):
        config = yaml.safe_load((HERE / 'application-container.yaml').read_text())
        self.assertFalse(config['spring']['boot']['admin']['server']['enabled'])
        self.assertFalse(config['spring']['boot']['admin']['client']['enabled'])
        self.assertEqual('configtree:/run/secrets/java/', config['spring']['config']['import'])
        self.assertFalse(config['yudao']['security']['mock-enable'])
        self.assertEqual('health', config['management']['endpoints']['web']['exposure']['include'])

    def test_jar_replaces_all_root_profiles_and_preserves_safe_entries(self):
        source, target = self.directory / 'source.jar', self.directory / 'clean.jar'
        with zipfile.ZipFile(source, 'w') as archive:
            for name in ('application.yaml', 'application-local.yaml', 'application-dev.yml',
                         'application-test.properties'):
                archive.writestr('BOOT-INF/classes/' + name, b'SOURCE_PROFILE_SECRET')
            archive.writestr('META-INF/MANIFEST.MF', b'Manifest-Version: 1.0\n')
            archive.writestr('BOOT-INF/classes/example/Safe.class', b'safe-class')
            archive.writestr('BOOT-INF/lib/safe-library.jar', b'safe-nested-bytes')
        with patch.object(self.prepare, 'clean_base', return_value=b'spring: {}\n'):
            removed = self.prepare.sanitized_jar(source, target)
        self.assertEqual(4, len(removed))
        with zipfile.ZipFile(target) as archive:
            profiles = {name for name in archive.namelist()
                        if name.startswith('BOOT-INF/classes/application')}
            self.assertEqual({'BOOT-INF/classes/application.yaml',
                              'BOOT-INF/classes/application-container.yaml'}, profiles)
            self.assertEqual(b'safe-class', archive.read('BOOT-INF/classes/example/Safe.class'))
            self.assertEqual(b'safe-nested-bytes', archive.read('BOOT-INF/lib/safe-library.jar'))
            for name in profiles:
                self.assertNotIn(b'SOURCE_PROFILE_SECRET', archive.read(name))

    def test_copy_tree_includes_packaged_skill_guides(self):
        source, target = self.directory / 'source', self.directory / 'target'
        (source / 'nested').mkdir(parents=True)
        (source / 'education_agent_v2/skills').mkdir(parents=True)
        for name in ('app.py', '.env', '.env.production', 'private.key', 'README.md',
                     'cached.pyc', 'nested/child.py', 'nested/token.txt',
                     'education_agent_v2/skills/lesson-design.md'):
            (source / name).write_text('synthetic-test-content')
        self.prepare.copy_tree(source, target)
        self.assertEqual({'app.py', 'nested/child.py', 'education_agent_v2/skills/lesson-design.md'},
                         {str(path.relative_to(target)) for path in target.rglob('*') if path.is_file()})

    def test_deployment_archive_includes_agent_schema_migrations_and_optional_ocr_configuration(self):
        exporter = load_script('export-release.py')
        with tarfile.open(fileobj=(archive := io.BytesIO()), mode='w:gz') as package:
            exporter.add_deployment_assets(package)
        archive.seek(0)
        with tarfile.open(fileobj=archive, mode='r:gz') as package:
            migration = package.extractfile('education/education_agent_approval.sql')
            self.assertIsNotNone(migration)
            self.assertIn(b'uk_ai_edu_action_approval', migration.read())
            summary = package.extractfile('education/education_agent_context_summary.sql')
            self.assertIsNotNone(summary)
            self.assertIn(b'context_summary_updated_at', summary.read())
            ocr_overlay = package.extractfile('education/paddleocr.compose.yaml')
            self.assertIsNotNone(ocr_overlay)
            self.assertIn(b'AGENT_V2_PADDLEOCR_ACCESS_TOKEN_FILE: /run/secrets/paddleocr-token', ocr_overlay.read())
            self.assertNotIn('education/secrets/paddleocr-token', package.getnames())

    @unittest.skipUnless(shutil.which('node'), 'frontend staging requires Node.js')
    def test_frontend_staging_checks_agent_contract_and_records_current_asset_hash(self):
        vendor = self.directory / 'yudao-ui/yudao-ui-admin-vben-master'
        web = vendor / 'apps/web-ele'
        dist = web / 'dist'
        dist.mkdir(parents=True)
        (vendor / 'pnpm-lock.yaml').write_text('lockfileVersion: 9\n')
        (dist / 'index.html').write_text('<!doctype html><title>fixture</title>')
        config = dist / '_app-config-fixture.js'
        config.write_text('window.config={"VITE_GLOB_API_URL":"http://localhost:48080/admin-api"}')
        asset = dist / 'agent.js'
        asset.write_text('const route="/chat-stream";')
        for relative in ('api/ai/education-agent/index.ts', 'store/education-agent.ts',
                         'store/education-agent-session-service.ts', 'views/education/agent/index.vue',
                         'views/education/agent/stream-state.ts', 'views/education/scan-assistant/index.vue'):
            file = web / 'src' / relative
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text('fixture ' + relative)
        command = ['node', str(HERE / 'prepare-frontend.mjs')]
        failed = subprocess.run(command, cwd=self.directory, capture_output=True)
        self.assertNotEqual(0, failed.returncode)
        self.assertIn(b'missing the current Agent', failed.stderr)
        self.assertIn('localhost', config.read_text())
        asset.write_text('const routes=["chat-stream/stop","/replay?","/continuation","resumeOnDisconnect"];')
        manifest_file = dist / 'education-agent-build.json'
        subprocess.run(command, cwd=self.directory, capture_output=True, check=True)
        original = json.loads(manifest_file.read_text())
        self.assertEqual(6, len(original['agentSourceFiles']))
        self.assertNotIn('localhost', config.read_text())
        subprocess.run(command, cwd=self.directory, capture_output=True, check=True)
        self.assertEqual(original, json.loads(manifest_file.read_text()))
        asset.write_text(asset.read_text() + '\n/* changed */')
        subprocess.run(command, cwd=self.directory, capture_output=True, check=True)
        self.assertNotEqual(
            original['frontendAssetsSha256'],
            json.loads(manifest_file.read_text())['frontendAssetsSha256'],
        )

    def test_copy_tree_rejects_file_and_directory_symlinks(self):
        for directory_link in (False, True):
            with self.subTest(directory_link=directory_link):
                source = self.directory / ('directory-link' if directory_link else 'file-link')
                source.mkdir()
                outside = self.directory / ('outside-dir' if directory_link else 'outside.py')
                if directory_link:
                    outside.mkdir()
                    (outside / 'private.py').write_text('synthetic-private-value')
                else:
                    outside.write_text('synthetic-private-value')
                (source / 'link.py').symlink_to(outside, target_is_directory=directory_link)
                with self.assertRaisesRegex(ValueError, 'symlinks'):
                    self.prepare.copy_tree(source, self.directory / 'destination')

    def test_copy_tree_rejects_source_root_symlink(self):
        outside = self.directory / 'outside-root'
        outside.mkdir()
        (outside / 'private.py').write_text('synthetic-private-value')
        source = self.directory / 'source-root-link'
        source.symlink_to(outside, target_is_directory=True)
        target = self.directory / 'destination'
        with self.assertRaisesRegex(ValueError, 'root symlinks'):
            self.prepare.copy_tree(source, target)
        self.assertFalse(target.exists())

    def test_main_uses_fresh_context_and_retains_previous_context_as_archive(self):
        project, release = self.directory / 'project', self.directory / 'release'
        release.mkdir()
        for name in ('agent-v2/src/package/app.py', 'agent-v2/src/package/.env.production',
                     'agent-v2/pyproject.toml', 'agent-v2/README.md',
                     'rag-reranker/reranker_service/app.py', 'rag-reranker/model-manifest.json'):
            path = project / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('synthetic-fixture')
        for name in ('agent-requirements.in', 'reranker-requirements.in',
                     'agent-requirements-linux-amd64-py313.lock',
                     'reranker-requirements-linux-amd64-py313.lock', 'nginx.conf'):
            (release / name).write_text('synthetic-fixture')
        (release / 'application-container.yaml').write_text('spring: {}\n')
        stale = release / 'staging/agent-src/src/deleted.py'
        stale.parent.mkdir(parents=True)
        stale.write_text('synthetic-old-code')
        old_env = stale.parent / '.env.production'
        old_env.write_text('SYNTHETIC_OLD_SECRET')
        source = self.directory / 'source.jar'
        with zipfile.ZipFile(source, 'w') as archive:
            archive.writestr('BOOT-INF/classes/application-local.yaml', 'SYNTHETIC_LOCAL_PROFILE')
        output = io.StringIO()
        with patch.object(self.prepare, 'ROOT', project), patch.object(self.prepare, 'HERE', release), \
                patch.object(self.prepare, 'clean_base', return_value=b'spring: {}\n'), \
                patch('sys.argv', ['prepare-release.py', '--jar', str(source)]), \
                contextlib.redirect_stdout(output):
            self.prepare.main()
        self.assertTrue((release / 'staging/agent-src/src/package/app.py').is_file())
        self.assertFalse((release / 'staging/agent-src/src/deleted.py').exists())
        self.assertFalse(any(path.name.startswith('.env') for path in (release / 'staging').rglob('*')))
        archives = list(release.glob('staging-archive-*'))
        self.assertEqual(1, len(archives))
        self.assertEqual('synthetic-old-code', (archives[0] / 'agent-src/src/deleted.py').read_text())
        self.assertEqual('SYNTHETIC_OLD_SECRET', (archives[0] / 'agent-src/src/.env.production').read_text())
        self.assertNotIn('SYNTHETIC_OLD_SECRET', output.getvalue())


class ConfigureEdgeTest(unittest.TestCase):
    def setUp(self):
        self.edge = load_script('configure-edge.py')
        self.template = (HERE / 'nginx.conf').read_text()

    def assert_canonical(self, origin, expected_host, expected_port):
        result = self.edge.render(origin, self.template)
        headers = (
            f'proxy_set_header Host {expected_host};',
            f'proxy_set_header X-Forwarded-Host {expected_host};',
            'proxy_set_header X-Forwarded-Proto https;',
            f'proxy_set_header X-Forwarded-Port {expected_port};',
        )
        global_headers = result.split('location = /healthz {', 1)[0]
        websocket_headers = result.split('location = /infra/ws {', 1)[1].split('}', 1)[0]
        for header in headers:
            self.assertEqual(2, result.count(header))
            self.assertEqual(1, global_headers.count(header))
            self.assertEqual(1, websocket_headers.count(header))
        for visitor_value in ('Host $host;', 'X-Forwarded-Host $host;',
                              'X-Forwarded-Proto $scheme;', 'X-Forwarded-Port $server_port;'):
            self.assertNotIn(visitor_value, result)
        self.assertEqual(2, result.count('proxy_set_header Forwarded "";'))
        self.assertEqual(2, result.count('proxy_set_header X-Forwarded-Prefix "";'))
        self.assertEqual(1, global_headers.count('proxy_set_header X-Education-Agent-Runtime-Key "";'))
        self.assertEqual(1, websocket_headers.count('proxy_set_header X-Education-Agent-Runtime-Key "";'))

    def test_https_default_and_explicit_443_render_canonical_api_and_websocket(self):
        for origin in ('https://School.Example', 'https://School.Example:443/',
                       'HTTPS://SCHOOL.EXAMPLE/'):
            with self.subTest(origin=origin):
                self.assert_canonical(origin, 'school.example', 443)

    def test_https_custom_port_and_ipv4_render_canonical_api_and_websocket(self):
        self.assert_canonical('https://School.Example:8443', 'school.example:8443', 8443)
        self.assert_canonical('https://192.0.2.10:9443/', '192.0.2.10:9443', 9443)

    def test_rejects_http_non_origin_urls_and_all_userinfo(self):
        origins = (
            'http://school.example', 'ftp://school.example', '//school.example',
            'https://user:password@school.example', 'https://user@school.example',
            'https://@school.example', 'https://:@school.example',
            'https://school.example/path', 'https://school.example?query=value',
            'https://school.example?', 'https://school.example#fragment',
            'https://school.example#',
        )
        for origin in origins:
            with self.subTest(origin=origin):
                with self.assertRaises(ValueError):
                    self.edge.render(origin, self.template)

    def test_rejects_control_characters_before_urlsplit_normalization(self):
        for value in ('\n', '\r', '\t', '\x00', '\x1f', '\x7f'):
            for origin in (value + 'https://school.example',
                           'https://school.exa' + value + 'mple',
                           'https://school.example' + value):
                with self.subTest(origin=repr(origin)):
                    with self.assertRaises(ValueError):
                        self.edge.render(origin, self.template)

    def test_rejects_header_and_nginx_directive_injection(self):
        origins = (
            'https://school.example\r\nX-Forwarded-Host: attacker.example',
            'https://school.example;add_header X-Test injected;',
            'https://school.example";include /tmp/attacker;',
            'https://school.example$http_host',
            'https://school.example\\attacker',
        )
        for origin in origins:
            with self.subTest(origin=repr(origin)):
                with self.assertRaises(ValueError):
                    self.edge.render(origin, self.template)

    def test_rejects_invalid_or_empty_explicit_ports(self):
        for port in ('0', '65536', '-1', 'abc', '', '443.0'):
            with self.subTest(port=port):
                with self.assertRaises(ValueError):
                    self.edge.render('https://school.example:' + port, self.template)

    def test_template_drift_is_rejected_for_every_header_pair(self):
        for header in ('proxy_set_header Host $host;',
                       'proxy_set_header X-Forwarded-Host $host;',
                       'proxy_set_header X-Forwarded-Proto $scheme;',
                       'proxy_set_header X-Forwarded-Port $server_port;'):
            for changed in (self.template.replace(header, '', 1),
                            self.template + '\n' + header):
                with self.subTest(header=header):
                    with self.assertRaisesRegex(ValueError, 'template changed'):
                        self.edge.render('https://school.example', changed)


class InitSecretsTest(unittest.TestCase):
    def setUp(self):
        self.init = load_script('init-secrets.py')
        self.temporary = tempfile.TemporaryDirectory(prefix='education-secret-test-')
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)
        self.secret_dir = self.directory / 'secrets'
        # Simulate Linux/root ownership without root, chown, real secrets or Docker.
        self.owners = {}
        self.real_lstat = Path.lstat

    def fake_lstat(self, path, *args, **kwargs):
        original = self.real_lstat(path, *args, **kwargs)
        if path not in self.owners:
            return original
        values = list(original)
        values[4] = self.owners[path]
        return os.stat_result(values)

    def invoke(self, *, token='a', imported_key='SYNTHETIC_MYBATIS_TEST_KEY', new=True):
        output = io.StringIO()
        argv = ['init-secrets.py'] + (['--new-database'] if new else [])
        # Patch only the real OS ownership calls; all permission/type/content
        # checks and file operations under this temporary directory remain real.
        with patch.object(self.init, 'ROOT', self.directory), \
                patch.object(self.init.sys, 'platform', 'linux'), \
                patch.object(self.init.os, 'geteuid', return_value=0), \
                patch.object(self.init.os, 'chown', side_effect=lambda path, uid, gid: self.owners.__setitem__(Path(path), uid)), \
                patch.object(Path, 'lstat', new=lambda path, *a, **kw: self.fake_lstat(path, *a, **kw)), \
                patch.object(self.init.sys, 'argv', argv), \
                patch.object(self.init.secrets, 'token_hex', side_effect=lambda count: token * (count * 2)), \
                patch.object(self.init.secrets, 'token_urlsafe', return_value='SYNTHETIC_NEW_DATABASE_KEY'), \
                patch.object(self.init.getpass, 'getpass', return_value=imported_key), \
                contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            try:
                self.init.main()
            except SystemExit as error:
                return error, output.getvalue()
        return None, output.getvalue()

    def initialized(self):
        error, _ = self.invoke()
        self.assertIsNone(error)

    def assert_rejected(self, **kwargs):
        error, output = self.invoke(**kwargs)
        self.assertIsInstance(error, SystemExit)
        self.assertNotIn('Secrets ready', output)
        return str(error)

    def test_creation_private_modes_no_printing_and_no_overwrite(self):
        error, first_output = self.invoke()
        self.assertIsNone(error)
        before = {path: path.read_bytes() for path in self.secret_dir.rglob('*') if path.is_file()}
        for name in ('agent-namespace', 'agent-checkpoint-url', 'reranker-token', 'java/education.agent.runtime-key'):
            self.assertEqual(0o600, stat.S_IMODE((self.secret_dir / name).stat().st_mode))
            self.assertEqual(10001, self.owners[self.secret_dir / name])
        self.assertEqual(0o700, stat.S_IMODE(self.secret_dir.stat().st_mode))
        error, second_output = self.invoke(token='b')
        self.assertIsNone(error)
        self.assertEqual(before, {path: path.read_bytes() for path in before})
        for content in before.values():
            self.assertNotIn(content.decode().strip(), first_output + second_output)

    def test_existing_private_wide_mode_and_wrong_owner_are_rejected(self):
        self.initialized()
        path = self.secret_dir / 'agent-namespace'
        path.chmod(0o644)
        self.assertIn('unsafe ownership/type/mode', self.assert_rejected())
        path.chmod(0o600)
        self.owners[path] = 10002
        self.assertIn('unsafe ownership/type/mode', self.assert_rejected())

    def test_existing_nonprivate_writable_mode_is_rejected(self):
        self.initialized()
        (self.secret_dir / 'mysql-password').chmod(0o644)
        self.assertIn('unsafe ownership/type/mode', self.assert_rejected())

    def test_existing_private_symlink_is_rejected_without_reading_target(self):
        self.initialized()
        path = self.secret_dir / 'agent-namespace'
        path.unlink()
        outside = self.directory / 'outside-value'
        outside.write_text('SYNTHETIC_OUTSIDE_SECRET')
        path.symlink_to(outside)
        message = self.assert_rejected()
        self.assertNotIn('SYNTHETIC_OUTSIDE_SECRET', message)

    def test_existing_empty_or_multiline_secret_is_rejected(self):
        self.initialized()
        path = self.secret_dir / 'agent-namespace'
        for content in ('', '   \n', 'first\nsecond', 'first\rsecond'):
            with self.subTest(kind=repr(content)):
                path.write_text(content)
                self.assertIn('empty or multiline', self.assert_rejected())

    def test_existing_mybatis_key_is_also_validated(self):
        self.initialized()
        key = self.secret_dir / 'java/MYBATIS_ENCRYPTOR_PASSWORD'
        original = key.read_text()
        for kind in ('writable', 'wrong-owner', 'empty', 'symlink'):
            with self.subTest(kind=kind):
                if key.is_symlink():
                    key.unlink()
                if key.exists():
                    key.chmod(0o600)
                key.write_text(original)
                key.chmod(0o444)
                self.owners[key] = 0
                if kind == 'writable':
                    key.chmod(0o644)
                elif kind == 'wrong-owner':
                    self.owners[key] = 10002
                elif kind == 'empty':
                    key.chmod(0o600)
                    key.write_text('')
                    key.chmod(0o444)
                else:
                    key.unlink()
                    outside = self.directory / 'mybatis-outside'
                    outside.write_text('SYNTHETIC_OUTSIDE_KEY')
                    key.symlink_to(outside)
                self.assert_rejected()

    def test_new_import_key_rejects_blank_or_multiline(self):
        for number, value in enumerate(('', '   ', 'first\nsecond', 'first\rsecond')):
            with self.subTest(kind=repr(value)):
                # Retain partial files, as the real provisioning script does.
                key = self.secret_dir / 'java/MYBATIS_ENCRYPTOR_PASSWORD'
                if key.exists():
                    key.unlink()
                self.assert_rejected(imported_key=value, new=False)

    def test_reused_postgres_password_is_url_escaped(self):
        self.initialized()
        password = 'SYNTHETIC:/@?#% PASSWORD'
        pg = self.secret_dir / 'postgres-agent-password'
        pg.chmod(0o600)
        pg.write_text(password)
        pg.chmod(0o444)
        (self.secret_dir / 'agent-checkpoint-url').unlink()
        error, output = self.invoke()
        self.assertIsNone(error)
        result = (self.secret_dir / 'agent-checkpoint-url').read_text()
        self.assertIn(':' + quote(password, safe='') + '@postgres:', result)
        self.assertNotIn(password, output)

    def test_secret_directory_symlinks_are_rejected(self):
        outside = self.directory / 'outside-directory'
        outside.mkdir()
        self.secret_dir.symlink_to(outside, target_is_directory=True)
        self.assertIn('symbolic link', self.assert_rejected())


if __name__ == '__main__':
    unittest.main()
