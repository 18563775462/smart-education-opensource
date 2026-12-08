"""Offline only: synthetic encrypted artifacts and fake Docker/SQL responses."""
import copy
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch

import education_release_backup as backup
import education_release_restore_container as restore


IMAGE = 'sha256:' + 'a' * 64
CREATED = '2026-10-26T01:00:00.123456Z'
DEFAULTS = backup.SchemaDefaults('utf8mb4', 'utf8mb4_unicode_ci')
SQL = (b'CREATE TABLE `Scores` (`id` int) ENGINE=InnoDB; '
       b'INSERT INTO `scores` VALUES (1),(2); '
       b'CREATE TABLE `users` (`name` text) ENGINE=InnoDB; '
       b"INSERT INTO `users` VALUES ('SYNTHETIC_PRIVATE_ROW');")


class FakeDocker:
    def __init__(self, *, mode=1, exists=False, schema_exists=False, mismatch=False, fail=None, version='9.6.0'):
        self.calls = []
        self.mode, self.exists, self.schema_exists = mode, exists, schema_exists
        self.mismatch, self.fail = mismatch, fail
        self.version = version

    def add(self, operation, *values):
        self.calls.append((operation, *values))
        if self.fail == operation:
            raise RuntimeError('Never report password / SYNTHETIC_PRIVATE_ROW / raw SQL')

    def verify_image(self, image_id):
        self.add('image', image_id)
        if image_id != IMAGE:
            raise backup.BackupError('MYSQL_IMAGE_IDENTITY_MISMATCH')
        return IMAGE

    def require_absent(self, resources):
        self.add('absent', resources)
        if self.exists:
            raise backup.BackupError('DOCKER_RESOURCE_ALREADY_EXISTS')

    def create_volume(self, name, marker, role):
        self.add('volume', name, marker, role)

    def initialize_secret(self, resources, image_id, marker):
        self.add('secret', resources)

    def start_mysql(self, resources, image_id, marker, mode, header):
        self.add('start', resources, mode)

    def wait_ready(self, container):
        self.add('ready', container)

    def stop_owned(self, container, marker):
        self.add('stop', container, marker)

    def mysql(self, container, data, *, schema=None):
        self.add('mysql', container, schema)
        if schema is not None:
            self.add('import', schema)
            return b''
        sql = data.decode()
        if sql == 'SELECT VERSION();':
            return self.version.encode()
        if sql == 'SELECT @@lower_case_table_names;':
            return str(self.mode).encode()
        if sql.startswith('SELECT COUNT(*) FROM information_schema.schemata'):
            return b'1' if self.schema_exists else b'0'
        if sql.startswith('CREATE DATABASE '):
            self.add('create-schema')
            return b''
        if "JSON_OBJECT('tables'" in sql:
            return json.dumps({'tables': [{'name': 'Scores', 'engine': 'InnoDB'}, {'name': 'users', 'engine': 'InnoDB'}],
                               'views': 0, 'triggers': 0, 'routines': 0, 'events': 0}).encode()
        if "JSON_OBJECT('defaultCharset'" in sql:
            return json.dumps(DEFAULTS.summary()).encode()
        if sql.startswith("SELECT CONCAT('ROWCOUNT:"):
            matches = re.findall(r"COUNT\(\*\)\) FROM `([^`]+)`\.`([^`]+)`", sql)
            lines = []
            for index, (database, name) in enumerate(matches):
                count, checksum = (2, 123) if name.lower() == 'scores' else (1, 999 if self.mismatch else 456)
                lines.extend([f'ROWCOUNT:{index}:{count}', f'{database}.{name}\t{checksum}'])
            return '\n'.join(lines).encode()
        raise AssertionError('Unexpected fake SQL operation')


class ArtifactRestoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix='education-independent-restore-test-')
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name).resolve() / 'private'
        self.artifact, self.source_report = 'source.edubak', 'source.json'
        self.key = os.urandom(32)
        self.seed()

    def seed(self, *, sql=SQL, mode=2, change=None, tamper=False, key=None):
        self.directory.mkdir(mode=0o700, exist_ok=True)
        envelope = backup.encrypt_backup(sql, self.key, CREATED, schema_defaults=DEFAULTS)
        names = ('Scores', 'users') if mode == 0 else ('scores', 'users')
        summary = {**backup.Fingerprint(((names[0], 2, 123), (names[1], 1, 456))).summary(), **DEFAULTS.summary()}
        source = {'formatVersion': 1, 'status': 'PASSED', 'sourceDatabase': backup.SOURCE_DATABASE,
                  'startedAt': CREATED, 'lowerCaseTableNames': mode, 'sourceBefore': summary,
                  'sourceAfter': copy.deepcopy(summary), 'restored': copy.deepcopy(summary),
                  'plaintextBytes': len(sql), 'plaintextSha256': hashlib.sha256(sql).hexdigest(),
                  'encryptedBytes': len(envelope), 'encryptedSha256': hashlib.sha256(envelope).hexdigest()}
        if change:
            source.update(change)
        if tamper:
            envelope = envelope[:-1] + bytes([envelope[-1] ^ 1])
        for name, value in ((self.artifact, envelope), (backup.KEY_NAME, key if key is not None else self.key),
                            (self.source_report, json.dumps(source).encode())):
            path = self.directory / name
            path.write_bytes(value)
            path.chmod(0o600)

    def run_drill(self, driver=None, **options):
        return restore.run_container_restore(directory=self.directory,
            artifact_name=options.pop('artifact_name', self.artifact), source_report_name=self.source_report,
            mysql_image_id=options.pop('mysql_image_id', IMAGE), driver=driver or FakeDocker(),
            environment=options.pop('environment', {'EDU_ALLOW_CONTAINER_RESTORE': '1'}), **options)

    def test_auth_hash_and_unsafe_sql_fail_before_any_docker_call(self):
        variants = ({'tamper': True}, {'key': os.urandom(32)},
                    {'change': {'encryptedSha256': '0' * 64}},
                    {'change': {'sourceDatabase': 'different-source'}},
                    {'change': {'status': 'FAILED'}}, {'change': {'formatVersion': True}},
                    {'sql': SQL + b'USE `ruoyi-vue-pro`;'},
                    {'sql': SQL + b'CREATE TABLE `scores` (`id` int) ENGINE=InnoDB;'})
        for variant in variants:
            with self.subTest(variant=tuple(variant)):
                self.seed(**variant)
                driver = FakeDocker()
                result = self.run_drill(driver)
                self.assertEqual('FAILED', result['status'])
                self.assertEqual([], driver.calls)
                self.assertTrue((self.directory / self.artifact).exists())

    def test_success_case2_to_case1_retains_every_artifact_and_new_resource(self):
        driver = FakeDocker()
        original = {name: (self.directory / name).read_bytes() for name in (self.artifact, backup.KEY_NAME, self.source_report)}
        result = self.run_drill(driver)
        self.assertEqual('PASSED', result['status'])
        self.assertEqual((2, 1), (result['sourceCaseMode'], result['destinationCaseMode']))
        self.assertEqual(result['expected'], result['restored'])
        self.assertTrue(result['containerStopped'])
        self.assertTrue(result['retained'])
        self.assertFalse(result['sourceDatabaseConnected'])
        self.assertFalse(result['sourceReportSigned'])
        self.assertIn('same-host', result['scope'])
        for name in result['resources'].values():
            self.assertRegex(name, restore.RESOURCE_PATTERN)
        self.assertFalse(any(call[0] in {'rm', 'remove', 'delete', 'drop'} for call in driver.calls))
        self.assertEqual(original, {name: (self.directory / name).read_bytes() for name in original})
        serialized = json.dumps(result)
        for value in ('SYNTHETIC_PRIVATE_ROW', 'CREATE TABLE', self.key.hex()):
            self.assertNotIn(value, serialized)
        self.assertEqual(json.loads(Path(result['reportPath']).read_text()), result)

    def test_case0_keeps_case_sensitive_destination(self):
        self.seed(sql=SQL.replace(b'INSERT INTO `scores`', b'INSERT INTO `Scores`'), mode=0)
        result = self.run_drill(FakeDocker(mode=0))
        self.assertEqual('PASSED', result['status'])
        self.assertEqual(0, result['destinationCaseMode'])

    def test_case_policy_mismatch_and_existing_schema_never_import(self):
        for driver in (FakeDocker(mode=0), FakeDocker(schema_exists=True)):
            with self.subTest(driver=driver.mode):
                result = self.run_drill(driver)
                self.assertEqual('FAILED', result['status'])
                self.assertFalse(any(call[0] in {'create-schema', 'import'} for call in driver.calls))

    def test_running_server_version_is_verified_before_create_or_import(self):
        driver = FakeDocker(version='8.4.0')
        result = self.run_drill(driver)
        self.assertEqual('DESTINATION_MYSQL_VERSION_MISMATCH', result['errorType'])
        self.assertFalse(any(call[0] in {'create-schema', 'import'} for call in driver.calls))

    def test_wrong_image_and_existing_resource_names_never_create_resources(self):
        for driver, image in ((FakeDocker(), 'sha256:' + 'b' * 64), (FakeDocker(exists=True), IMAGE)):
            with self.subTest(exists=driver.exists):
                result = self.run_drill(driver, mysql_image_id=image)
                self.assertEqual('FAILED', result['status'])
                self.assertFalse(any(call[0] in {'volume', 'secret', 'start'} for call in driver.calls))

    def test_fingerprint_mismatch_and_process_error_keep_resources_and_redact(self):
        for driver in (FakeDocker(mismatch=True), FakeDocker(fail='ready')):
            with self.subTest(fail=driver.fail):
                result = self.run_drill(driver)
                self.assertEqual('FAILED', result['status'])
                self.assertIn('resources', result)
                self.assertFalse(any(call[0] in {'stop', 'rm', 'drop', 'delete'} for call in driver.calls))
                self.assertNotIn('SYNTHETIC_PRIVATE_ROW', json.dumps(result))
                self.assertNotIn('raw SQL', json.dumps(result))

    def test_approval_and_leaf_guards_prevent_docker_access(self):
        for options in ({'environment': {}}, {'artifact_name': '../source.edubak'}):
            driver = FakeDocker()
            result = self.run_drill(driver, **options)
            self.assertEqual('FAILED', result['status'])
            self.assertEqual([], driver.calls)


class DriverArgumentTests(unittest.TestCase):
    def setUp(self):
        class Runner:
            def __init__(self):
                self.calls, self.output = [], b''
            def run(self, args, **kwargs):
                self.calls.append((args, kwargs))
                return self.output
        self.runner = Runner()
        self.driver = restore.DockerDriver(self.runner)
        self.driver.prefix = ['/fixed/docker', '--host=unix:///local/docker.sock']
        self.marker = '1' * 32
        self.resources = {role: 'edu-restore-' + self.marker + '-' + suffix for role, suffix in
                          (('container', 'mysql'), ('initializer', 'init'), ('data', 'data'), ('secrets', 'secrets'))}

    def test_mysql_only_uses_local_socket_private_defaults_and_fixed_sql_mode(self):
        self.driver.mysql(self.resources['container'], b'SYNTHETIC_SQL', schema='edu_restore_drill_20261026_012345abcdef')
        args, options = self.runner.calls[-1]
        self.assertIn('--protocol=SOCKET', args)
        self.assertIn('--socket=' + restore.SOCKET, args)
        self.assertIn('--defaults-file=' + restore.DEFAULTS_FILE, args)
        self.assertIn('--init-command=' + backup.IMPORT_SQL_INIT, args)
        self.assertIn('--skip-reconnect', args)
        self.assertIn('--local-infile=0', args)
        self.assertFalse(any('--password' in value or '--protocol=TCP' in value for value in args))
        self.assertEqual(b'SYNTHETIC_SQL', options['input_data'])

    def test_secret_only_on_stdin_and_run_has_no_network_ports_host_mounts(self):
        self.driver.initialize_secret(self.resources, IMAGE, self.marker)
        init_args, init_options = self.runner.calls[-1]
        self.assertIn('--interactive', init_args)
        self.assertEqual(65, len(init_options['input_data']))
        self.assertNotIn(init_options['input_data'].strip().decode(), ' '.join(init_args))
        self.assertIn('umask 077', init_args[-1])
        self.assertIn('set -C', init_args[-1])
        self.assertIn('chmod 600', init_args[-1])
        self.driver.start_mysql(self.resources, IMAGE, self.marker, 1, DEFAULTS.summary())
        for args, _options in self.runner.calls:
            self.assertEqual('none', args[args.index('--network') + 1])
            self.assertIn('--pull=never', args)
            self.assertIn(IMAGE, args)
            self.assertNotIn('--publish', args)
            self.assertFalse(any('type=bind' in value for value in args))
            self.assertNotIn('--rm', args)
        args = self.runner.calls[-1][0]
        self.assertIn('--lower-case-table-names=1', args)
        self.assertIn('--secure-file-priv=NULL', args)
        self.assertIn('--read-only', args)

    def test_image_mismatch_and_nonimmutable_image_are_rejected(self):
        for metadata in ({'Id': IMAGE, 'Architecture': 'arm64', 'Os': 'linux', 'RepoTags': ['mysql:9.6.0']},
                         {'Id': IMAGE, 'Architecture': 'amd64', 'Os': 'linux', 'RepoTags': ['untrusted:9.6.0']}):
            self.runner.output = json.dumps([metadata]).encode()
            with patch.object(self.driver, 'connect'), self.assertRaisesRegex(backup.BackupError, 'IDENTITY_MISMATCH'):
                self.driver.verify_image(IMAGE)
            if metadata['RepoTags'] == ['mysql:9.6.0']:
                args = self.runner.calls[-1][0]
                self.assertEqual('linux/amd64', args[args.index('--platform') + 1])
        with self.assertRaisesRegex(backup.BackupError, 'IMMUTABLE_MYSQL_IMAGE_ID_REQUIRED'):
            self.driver.verify_image('mysql:latest')

    def test_containerd_index_and_child_ids_can_differ_without_mutable_tag_fallback(self):
        child_id = 'sha256:' + 'b' * 64
        root = {'Id': IMAGE, 'RepoTags': ['mysql:9.6.0']}
        child = {'Id': child_id, 'Architecture': 'amd64', 'Os': 'linux'}
        with patch.object(self.driver, 'connect'), patch.object(self.driver, 'call', side_effect=[
                json.dumps([root]).encode(), json.dumps([child]).encode()]) as call:
            self.assertEqual(IMAGE, self.driver.verify_image(IMAGE))
        self.assertEqual(child_id, self.driver.verified_child_id)
        self.assertEqual(('image', 'inspect', IMAGE), call.call_args_list[0].args)
        self.assertEqual(('image', 'inspect', '--platform', 'linux/amd64', IMAGE), call.call_args_list[1].args)
        # Every run still receives the reviewed immutable root/index ID.
        self.driver.initialize_secret(self.resources, IMAGE, self.marker)
        self.assertIn(IMAGE, self.runner.calls[-1][0])
        self.assertNotIn(child_id, self.runner.calls[-1][0])
        self.assertNotIn('mysql:9.6.0', self.runner.calls[-1][0])

    def test_wrong_root_identity_is_rejected_without_resolving_any_child(self):
        root = {'Id': 'sha256:' + 'c' * 64, 'RepoTags': ['mysql:9.6.0']}
        with patch.object(self.driver, 'connect'), patch.object(self.driver, 'call', return_value=json.dumps([root]).encode()) as call:
            with self.assertRaisesRegex(backup.BackupError, 'IDENTITY_MISMATCH'):
                self.driver.verify_image(IMAGE)
        self.assertEqual(1, call.call_count)

    def test_remote_docker_context_is_rejected_before_any_server_call(self):
        self.runner.output = json.dumps([{'Endpoints': {'docker': {'Host': 'tcp://remote.example:2375'}}}]).encode()
        with patch.object(Path, 'is_file', return_value=True), patch.object(os, 'access', return_value=True), \
                self.assertRaisesRegex(backup.BackupError, 'LOCAL_UNIX_SOCKET_REQUIRED'):
            self.driver.connect()
        self.assertEqual(1, len(self.runner.calls))
        self.assertEqual(['context', 'inspect'], self.runner.calls[0][0][-2:])

    def test_never_stop_a_container_with_different_owner_label(self):
        self.runner.output = json.dumps({restore.LABEL: 'other-owner'}).encode()
        with self.assertRaisesRegex(backup.BackupError, 'OWNERSHIP_MISMATCH'):
            self.driver.stop_owned(self.resources['container'], self.marker)
        self.assertFalse(any('stop' in args for args, _ in self.runner.calls))

    def test_resource_names_and_original_source_schema_are_rejected(self):
        for value in ('mysql', 'existing-container', '../other', 'edu-restore-' + self.marker + '-mysql;id'):
            with self.subTest(value=value), self.assertRaises(backup.BackupError):
                restore.resource_name(value)
        before = len(self.runner.calls)
        with self.assertRaises(backup.BackupError):
            self.driver.mysql(self.resources['container'], b'', schema=backup.SOURCE_DATABASE)
        self.assertEqual(before, len(self.runner.calls))


if __name__ == '__main__':
    unittest.main()
