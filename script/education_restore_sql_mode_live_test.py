"""Verify quote escaping on our STOPPED, isolated restored Docker instance only.

Creates and retains a new synthetic schema. Never connects to the source MySQL.
Temporarily changes only this owned instance's global sql_mode, restores it and
stops the instance again. Does not print SQL values, passwords or raw errors.
"""
import argparse
import fcntl
import json
import os
from pathlib import Path
import re
import sys
import uuid

import education_release_backup as backup
import education_release_restore_container as restore


PROBE_SQL = (
    'CREATE TABLE `guard_sentinel` (`id` int PRIMARY KEY) ENGINE=InnoDB;'
    'INSERT INTO `guard_sentinel` VALUES (1);'
    'CREATE TABLE `guard_payload` (`value` text) ENGINE=InnoDB;'
    # One literal under the fixed safe mode, but statement boundaries under
    # NO_BACKSLASH_ESCAPES. The import client MUST override the server default.
    r"INSERT INTO `guard_payload` VALUES ('a\'); DROP TABLE `guard_sentinel`; -- ');"
).encode()


def run_probe(directory, report_name):
    report = {'formatVersion': 1, 'status': 'FAILED', 'stage': 'approval',
              'sourceDatabaseConnected': False, 'retained': True, 'startedAt': backup.utc_now()}
    private, driver, client, lock_fd = None, None, None, None
    container, marker, old_mode, started, mode_changed = None, None, None, False, False
    output_name = 'sql_mode_probe_' + uuid.uuid4().hex + '.json'
    try:
        if os.environ.get('EDU_ALLOW_CONTAINER_RESTORE') != '1':
            raise backup.BackupError('EXPLICIT_CONTAINER_RESTORE_APPROVAL_REQUIRED')
        private = backup.PrivateDirectory(Path(directory)).__enter__()
        report['reportPath'] = str(private.path / output_name)
        previous = json.loads(private.read(report_name, 256 * 1024))
        if (previous.get('status') != 'PASSED' or previous.get('containerStopped') is not True
                or previous.get('sourceDatabaseConnected') is not False
                or previous.get('scope') != 'same-host-independent-docker-mysql-not-offsite-or-cross-region-recovery'):
            raise backup.BackupError('PASSED_INDEPENDENT_RESTORE_REQUIRED')
        container = restore.resource_name(previous['resources']['container'])
        marker = container.split('-')[2]
        # Keep the inode: unlinking an advisory lock would allow a new process
        # to lock a different inode while the first one still owns the instance.
        lock_fd = os.open('probe_lock_' + marker + '.lock', os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW,
                          0o600, dir_fd=private.fd)
        private._file(os.fstat(lock_fd))
        try:
            fcntl.flock(lock_fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise backup.BackupError('RESTORED_INSTANCE_PROBE_BUSY') from None
        original_schema = backup._safe_schema(previous['restoreDatabase'])
        expected = previous['expected']
        defaults = backup.SchemaDefaults(expected['defaultCharset'], expected['defaultCollation'])
        driver = restore.DockerDriver()
        driver.connect()
        instance = json.loads(driver.call('inspect', container))[0]
        if (instance['Config'].get('Labels', {}).get(restore.LABEL) != marker
                or instance['HostConfig']['NetworkMode'] != 'none'
                or instance['HostConfig'].get('PortBindings')
                or instance['Config']['Image'] != previous['imageId']):
            raise backup.BackupError('OWNED_ISOLATED_INSTANCE_REQUIRED')
        if instance['State']['Running']:
            raise backup.BackupError('RESTORED_INSTANCE_ALREADY_IN_USE')
        report['stage'] = 'start-owned-stopped-instance'
        # A transport error is not proof the start was not applied.
        started = True
        driver.call('start', container)
        driver.wait_ready(container)
        client = restore.ContainerMySqlClient(driver, container)
        old_mode = client.query('SELECT @@GLOBAL.sql_mode;').strip().decode('ascii')
        if not re.fullmatch('[A-Z0-9_,]*', old_mode):
            raise backup.BackupError('UNEXPECTED_SQL_MODE_ENCODING')
        report['stage'] = 'create-retained-synthetic-schema'
        schema = 'edu_restore_drill_' + backup.utc_now()[:10].replace('-', '') + '_' + uuid.uuid4().hex[:12]
        if client.schema_exists(schema):
            raise backup.BackupError('RESTORE_SCHEMA_ALREADY_EXISTS')
        backup.validate_dump(PROBE_SQL, ('guard_sentinel', 'guard_payload'), case_mode=client.case_mode())
        client.create_schema(schema, defaults.character_set, defaults.collation)
        report['syntheticSchema'] = schema
        report['stage'] = 'verify-import-session-overrides-server-default'
        # Likewise restore the old value even if acknowledgement is lost.
        mode_changed = True
        client.query("SET GLOBAL sql_mode='NO_BACKSLASH_ESCAPES';")
        if client.query('SELECT @@GLOBAL.sql_mode;').strip() != b'NO_BACKSLASH_ESCAPES':
            raise backup.BackupError('PROBE_GLOBAL_MODE_NOT_APPLIED')
        if client.query('SELECT @@SESSION.sql_mode;').strip() != b'NO_AUTO_VALUE_ON_ZERO':
            raise backup.BackupError('IMPORT_SESSION_MODE_NOT_PINNED')
        client.import_dump(schema, PROBE_SQL)
        rows = driver.mysql(container, b'SELECT COUNT(*) FROM `guard_sentinel`;', schema=schema).strip()
        strings = driver.mysql(container, b"SELECT COUNT(*) FROM `guard_payload` WHERE `value` LIKE '%DROP TABLE%';", schema=schema).strip()
        if rows != b'1' or strings != b'1':
            raise backup.BackupError('QUOTE_BOUNDARY_PROBE_FAILED')
        report.update(serverDefaultWasHostile=True, sessionModePinned=True,
                      syntheticSentinelPreserved=True, payloadStoredOnlyAsData=True)
        report['stage'] = 'recheck-original-restored-data'
        tables = client.metadata(original_schema)
        actual = {**client.fingerprint(original_schema, tables).summary(), **client.schema_defaults(original_schema).summary()}
        if actual != expected:
            raise backup.BackupError('ORIGINAL_RESTORED_DATA_CHANGED')
        report['originalRestoredFingerprintUnchanged'] = True
        report.update(status='PASSED', stage='complete')
    except Exception as error:
        report['errorType'] = error.code if isinstance(error, backup.BackupError) else type(error).__name__
    finally:
        if mode_changed:
            try:
                client.query("SET GLOBAL sql_mode='" + old_mode + "';")
                if client.query('SELECT @@GLOBAL.sql_mode;').strip().decode('ascii') != old_mode:
                    raise backup.BackupError('PROBE_GLOBAL_MODE_RESTORE_FAILED')
                report['serverGlobalModeRestored'] = True
            except Exception:
                report.update(status='FAILED', cleanupErrorType='PROBE_GLOBAL_MODE_RESTORE_FAILED')
        if started:
            try:
                driver.stop_owned(container, marker)
                report['containerStopped'] = True
            except Exception:
                report.update(status='FAILED', cleanupErrorType='OWNED_CONTAINER_STOP_FAILED')
        report['completedAt'] = backup.utc_now()
        if private is not None:
            try:
                private.write_new(output_name, backup.canonical_json(report) + b'\n')
            except Exception:
                report.update(status='FAILED', reportWriteErrorType='PRIVATE_REPORT_WRITE_FAILED')
            finally:
                private.__exit__(None, None, None)
        if lock_fd is not None:
            os.close(lock_fd)
    return report


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--directory', type=Path, default=backup.DEFAULT_DIRECTORY)
    parser.add_argument('--restore-report', required=True)
    args = parser.parse_args()
    result = run_probe(args.directory, args.restore_report)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result['status'] == 'PASSED' else 1)
