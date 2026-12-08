"""Offline guard regression for the owned-clone SQL mode probe.

All Docker, MySQL and private storage dependencies are fakes. No real backup,
credentials, database, container or volume is read or changed by these tests.
"""
import contextlib
import copy
import fcntl
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import education_release_backup as backup
import education_release_restore_container as restore
import education_restore_sql_mode_live_test as probe


MARKER = '1' * 32
CONTAINER = 'edu-restore-' + MARKER + '-mysql'
IMAGE = 'sha256:' + 'a' * 64
SCHEMA = 'edu_restore_drill_20261026_012345abcdef'
DEFAULTS = backup.SchemaDefaults('utf8mb4', 'utf8mb4_unicode_ci')
EXPECTED = {'tableCount': 1, 'rowCount': 7, 'fingerprintSha256': 'b' * 64, **DEFAULTS.summary()}
LEAF_GUARD = backup.PrivateDirectory._leaf
FILE_GUARD = backup.PrivateDirectory._file


def restore_report():
    return {'status': 'PASSED', 'containerStopped': True, 'sourceDatabaseConnected': False,
            'scope': 'same-host-independent-docker-mysql-not-offsite-or-cross-region-recovery',
            'resources': {'container': CONTAINER}, 'restoreDatabase': SCHEMA,
            'expected': copy.deepcopy(EXPECTED), 'imageId': IMAGE}


def instance():
    return {'Config': {'Labels': {restore.LABEL: MARKER}, 'Image': IMAGE},
            'HostConfig': {'NetworkMode': 'none', 'PortBindings': {}},
            'State': {'Running': False}}


class PrivateStorage:
    _file = staticmethod(FILE_GUARD)

    def __init__(self, previous, directory):
        self.path = directory
        self.fd = None
        self.previous, self.written, self.closed = previous, [], False

    def __enter__(self):
        self.fd = os.open(self.path, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
        return self

    def __exit__(self, *_):
        self.closed = True
        if self.fd is not None:
            os.close(self.fd)
            self.fd = None

    def read(self, name, maximum):
        LEAF_GUARD(name)
        return json.dumps(self.previous).encode()

    def write_new(self, name, content):
        LEAF_GUARD(name)
        self.written.append((name, json.loads(content)))


class FakeDriver:
    def __init__(self, state, *, ack_lost_start=False):
        self.state, self.calls = state, []
        self.ack_lost_start = ack_lost_start

    def connect(self):
        self.calls.append(('connect',))

    def call(self, *args):
        self.calls.append(args)
        if args == ('inspect', CONTAINER):
            return json.dumps([self.state]).encode()
        if args == ('start', CONTAINER):
            self.state['State']['Running'] = True
            if self.ack_lost_start:
                raise RuntimeError('SYNTHETIC_START_ACK_LOST_SECRET')
            return b''
        raise AssertionError('Unexpected Docker operation')

    def wait_ready(self, container):
        self.calls.append(('wait-ready', container))

    def stop_owned(self, container, marker):
        self.calls.append(('stop-owned', container, marker))
        self.state['State']['Running'] = False

    def mysql(self, container, sql, *, schema):
        self.calls.append(('mysql-read', container, schema))
        backup._safe_schema(schema)
        return b'1'


class FakeClient:
    def __init__(self, *, mismatch=False, exists=False, old_mode='STRICT_TRANS_TABLES', failure=False, ack_lost_set=False):
        self.mode = old_mode
        self.mismatch, self.exists, self.failure = mismatch, exists, failure
        self.calls = []
        self.ack_lost_set = ack_lost_set

    def query(self, sql):
        self.calls.append(('query', sql))
        if self.failure:
            raise RuntimeError('SYNTHETIC_SECRET_PASSWORD and PRIVATE_ROW should never be printed')
        if sql == 'SELECT @@GLOBAL.sql_mode;':
            return self.mode.encode()
        if sql.startswith("SET GLOBAL sql_mode='"):
            self.mode = sql.split("'")[1]
            if self.mode == 'NO_BACKSLASH_ESCAPES' and self.ack_lost_set:
                self.ack_lost_set = False
                raise RuntimeError('SYNTHETIC_SET_ACK_LOST_SECRET')
            return b''
        if sql == 'SELECT @@SESSION.sql_mode;':
            return b'NO_AUTO_VALUE_ON_ZERO'
        raise AssertionError('Unexpected fake query')

    def schema_exists(self, schema):
        backup._safe_schema(schema)
        self.calls.append(('exists', schema))
        return self.exists

    def case_mode(self):
        return 1

    def create_schema(self, schema, character_set, collation):
        backup._safe_schema(schema)
        self.calls.append(('create', schema))

    def import_dump(self, schema, plaintext):
        backup._safe_schema(schema)
        self.calls.append(('import', schema))
        if plaintext != probe.PROBE_SQL:
            raise AssertionError('Probe imported unexpected SQL')

    def metadata(self, schema):
        if schema != SCHEMA:
            raise AssertionError('Probe read unexpected restored schema')
        return ('business_table',)

    def fingerprint(self, schema, tables):
        expected = {key: EXPECTED[key] for key in ('tableCount', 'rowCount', 'fingerprintSha256')}
        if self.mismatch:
            expected['rowCount'] += 1
        class Fingerprint:
            def summary(self):
                return expected
        return Fingerprint()

    def schema_defaults(self, schema):
        return DEFAULTS


class ProbeGuardTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix='education-probe-lock-unit-')
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name).resolve()

    def run_probe(self, *, approved=True, previous=None, state=None, client=None, driver=None, report_name='retained-report.json'):
        storage = PrivateStorage(restore_report() if previous is None else previous, self.directory)
        driver = driver or FakeDriver(instance() if state is None else state)
        client = client or FakeClient()
        output = io.StringIO()
        env = {'EDU_ALLOW_CONTAINER_RESTORE': '1'} if approved else {}
        with patch.dict(probe.os.environ, env, clear=True), \
                patch.object(probe.backup, 'PrivateDirectory', return_value=storage) as private_factory, \
                patch.object(probe.restore, 'DockerDriver', return_value=driver) as driver_factory, \
                patch.object(probe.restore, 'ContainerMySqlClient', return_value=client) as client_factory, \
                contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            result = probe.run_probe(self.directory, report_name)
        return result, storage, driver, client, private_factory, driver_factory, client_factory, output.getvalue()

    def test_missing_authorization_never_opens_storage_docker_or_database(self):
        result, storage, driver, client, private_factory, driver_factory, client_factory, output = self.run_probe(approved=False)
        self.assertEqual('EXPLICIT_CONTAINER_RESTORE_APPROVAL_REQUIRED', result['errorType'])
        private_factory.assert_not_called()
        driver_factory.assert_not_called()
        client_factory.assert_not_called()
        self.assertEqual([], driver.calls)
        self.assertEqual([], client.calls)
        self.assertEqual([], storage.written)
        self.assertEqual('', output)

    def test_running_clone_is_neither_started_nor_stopped_and_never_queries_mysql(self):
        state = instance()
        state['State']['Running'] = True
        result, _, driver, client, _, _, client_factory, _ = self.run_probe(state=state)
        self.assertEqual('RESTORED_INSTANCE_ALREADY_IN_USE', result['errorType'])
        self.assertEqual([('connect',), ('inspect', CONTAINER)], driver.calls)
        self.assertEqual([], client.calls)
        client_factory.assert_not_called()
        self.assertNotIn('containerStopped', result)

    def test_busy_existing_private_lock_never_accesses_docker_or_mysql(self):
        lock_path = self.directory / ('probe_lock_' + MARKER + '.lock')
        owner = os.open(lock_path, os.O_RDWR | os.O_CREAT | os.O_EXCL, 0o600)
        try:
            fcntl.flock(owner, fcntl.LOCK_EX | fcntl.LOCK_NB)
            inode = lock_path.stat().st_ino
            result, _, driver, client, _, driver_factory, client_factory, _ = self.run_probe()
            self.assertEqual('RESTORED_INSTANCE_PROBE_BUSY', result['errorType'])
            self.assertEqual('FAILED', result['status'])
            driver_factory.assert_not_called()
            client_factory.assert_not_called()
            self.assertEqual([], driver.calls)
            self.assertEqual([], client.calls)
            self.assertEqual(inode, lock_path.stat().st_ino)
        finally:
            os.close(owner)

    def test_success_keeps_lock_inode_but_releases_advisory_ownership(self):
        lock_path = self.directory / ('probe_lock_' + MARKER + '.lock')
        original = os.open(lock_path, os.O_RDWR | os.O_CREAT | os.O_EXCL, 0o600)
        inode = os.fstat(original).st_ino
        os.close(original)
        result, *_ = self.run_probe()
        self.assertEqual('PASSED', result['status'])
        self.assertEqual(inode, lock_path.stat().st_ino)
        descriptor = os.open(lock_path, os.O_RDWR | os.O_NOFOLLOW)
        try:
            fcntl.flock(descriptor, fcntl.LOCK_EX | fcntl.LOCK_NB)
        finally:
            os.close(descriptor)

    def test_start_ack_loss_still_stops_owned_instance_and_never_reports_pass(self):
        driver = FakeDriver(instance(), ack_lost_start=True)
        result, _, driver, client, _, _, client_factory, output = self.run_probe(driver=driver)
        self.assertEqual('FAILED', result['status'])
        self.assertEqual('RuntimeError', result['errorType'])
        self.assertTrue(result['containerStopped'])
        self.assertIn(('start', CONTAINER), driver.calls)
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)
        self.assertFalse(driver.state['State']['Running'])
        client_factory.assert_not_called()
        self.assertEqual([], client.calls)
        self.assertNotIn('SYNTHETIC_START_ACK_LOST_SECRET', json.dumps(result) + output)

    def test_global_set_ack_loss_still_restores_and_stops_but_never_reports_pass(self):
        client = FakeClient(ack_lost_set=True)
        result, _, driver, client, _, _, _, output = self.run_probe(client=client)
        self.assertEqual('FAILED', result['status'])
        self.assertEqual('RuntimeError', result['errorType'])
        self.assertTrue(result['serverGlobalModeRestored'])
        self.assertTrue(result['containerStopped'])
        self.assertEqual('STRICT_TRANS_TABLES', client.mode)
        self.assertIn(('query', "SET GLOBAL sql_mode='NO_BACKSLASH_ESCAPES';"), client.calls)
        self.assertIn(('query', "SET GLOBAL sql_mode='STRICT_TRANS_TABLES';"), client.calls)
        self.assertFalse(any(call[0] == 'import' for call in client.calls))
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)
        self.assertFalse(driver.state['State']['Running'])
        self.assertNotIn('SYNTHETIC_SET_ACK_LOST_SECRET', json.dumps(result) + output)

    def test_owner_network_ports_and_immutable_image_mismatch_forbid_all_writes(self):
        states = []
        state = instance()
        state['Config']['Labels'][restore.LABEL] = 'other-owner'
        states.append(state)
        state = instance()
        state['HostConfig']['NetworkMode'] = 'bridge'
        states.append(state)
        state = instance()
        state['HostConfig']['PortBindings'] = {'3306/tcp': [{'HostPort': '3306'}]}
        states.append(state)
        state = instance()
        state['Config']['Image'] = 'mysql:9.6.0'
        states.append(state)
        for index, state in enumerate(states):
            with self.subTest(index=index):
                result, _, driver, client, _, _, client_factory, _ = self.run_probe(state=state)
                self.assertEqual('OWNED_ISOLATED_INSTANCE_REQUIRED', result['errorType'])
                self.assertEqual([('connect',), ('inspect', CONTAINER)], driver.calls)
                self.assertEqual([], client.calls)
                client_factory.assert_not_called()

    def test_unsuccessful_or_nonisolated_previous_reports_never_access_docker(self):
        for change in ({'status': 'FAILED'}, {'containerStopped': False},
                       {'sourceDatabaseConnected': True}, {'scope': 'same-instance-schema-only'}):
            with self.subTest(field=next(iter(change))):
                previous = restore_report()
                previous.update(change)
                result, _, driver, client, _, driver_factory, client_factory, _ = self.run_probe(previous=previous)
                self.assertEqual('PASSED_INDEPENDENT_RESTORE_REQUIRED', result['errorType'])
                driver_factory.assert_not_called()
                client_factory.assert_not_called()
                self.assertEqual([], driver.calls)
                self.assertEqual([], client.calls)

    def test_original_source_schema_and_unsafe_report_names_are_rejected(self):
        previous = restore_report()
        previous['restoreDatabase'] = backup.SOURCE_DATABASE
        for options in ({'previous': previous}, {'report_name': '../outside.json'}):
            with self.subTest(kind=next(iter(options))):
                result, _, driver, client, _, driver_factory, client_factory, _ = self.run_probe(**options)
                self.assertEqual('FAILED', result['status'])
                driver_factory.assert_not_called()
                client_factory.assert_not_called()
                self.assertEqual([], driver.calls)
                self.assertEqual([], client.calls)

    def test_probe_sql_parses_exactly_two_synthetic_tables(self):
        self.assertEqual({'guard_sentinel', 'guard_payload'}, backup.validate_dump(
            probe.PROBE_SQL, ('guard_sentinel', 'guard_payload'), case_mode=1))
        tokens = list(backup._sql_tokens(probe.PROBE_SQL.decode()))
        words = [token.value.upper() for token in tokens if token.kind == 'word']
        self.assertEqual(2, words.count('CREATE'))
        self.assertEqual(2, words.count('INSERT'))
        self.assertNotIn('DROP', words)
        self.assertNotIn('USE', words)
        self.assertTrue(any('DROP TABLE' in token.value for token in tokens if token.kind == 'string'))

    def test_success_restores_global_mode_stops_owned_clone_and_retains_schema(self):
        result, storage, driver, client, _, _, _, output = self.run_probe()
        self.assertEqual('PASSED', result['status'])
        for key in ('syntheticSentinelPreserved', 'payloadStoredOnlyAsData',
                    'originalRestoredFingerprintUnchanged', 'serverGlobalModeRestored', 'containerStopped', 'retained'):
            self.assertTrue(result[key])
        self.assertFalse(result['sourceDatabaseConnected'])
        self.assertEqual('STRICT_TRANS_TABLES', client.mode)
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)
        self.assertEqual(1, len(storage.written))
        self.assertEqual(result, storage.written[0][1])
        self.assertTrue(storage.closed)
        self.assertRegex(result['syntheticSchema'], backup.TARGET_PATTERN)
        self.assertFalse(any(call[0] in {'rm', 'delete', 'drop'} for call in driver.calls))
        self.assertNotIn('DROP TABLE', json.dumps(result))
        self.assertEqual('', output)

    def test_existing_new_schema_never_overwrites_and_only_stops_its_owned_clone(self):
        result, _, driver, client, _, _, _, _ = self.run_probe(client=FakeClient(exists=True))
        self.assertEqual('RESTORE_SCHEMA_ALREADY_EXISTS', result['errorType'])
        self.assertFalse(any(call[0] in {'create', 'import'} for call in client.calls))
        self.assertFalse(any('SET GLOBAL' in str(call) for call in client.calls))
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)

    def test_unsafe_old_mode_does_not_enter_cleanup_sql_or_create_schema(self):
        result, _, driver, client, _, _, _, _ = self.run_probe(client=FakeClient(old_mode="STRICT';DANGER"))
        self.assertEqual('UNEXPECTED_SQL_MODE_ENCODING', result['errorType'])
        self.assertEqual([('query', 'SELECT @@GLOBAL.sql_mode;')], client.calls)
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)

    def test_runtime_exception_is_redacted_and_owned_clone_is_stopped(self):
        result, _, driver, _, _, _, _, output = self.run_probe(client=FakeClient(failure=True))
        self.assertEqual('RuntimeError', result['errorType'])
        self.assertNotIn('SYNTHETIC_SECRET_PASSWORD', json.dumps(result) + output)
        self.assertNotIn('PRIVATE_ROW', json.dumps(result) + output)
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)

    def test_original_fingerprint_mismatch_is_not_reported_as_success(self):
        result, _, driver, client, _, _, _, _ = self.run_probe(client=FakeClient(mismatch=True))
        self.assertEqual('FAILED', result['status'])
        self.assertEqual('ORIGINAL_RESTORED_DATA_CHANGED', result['errorType'])
        self.assertTrue(result['serverGlobalModeRestored'])
        self.assertEqual('STRICT_TRANS_TABLES', client.mode)
        self.assertIn(('stop-owned', CONTAINER, MARKER), driver.calls)


if __name__ == '__main__':
    unittest.main()
