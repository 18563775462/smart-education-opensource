"""Offline tests only: fake DB/CLI dependencies; never connect to MySQL or dump real data.

agent-v2/.venv/bin/python -m unittest discover -s script -p test_education_release_backup.py -v
"""
import json
import os
from pathlib import Path
import stat
import struct
import sys
import tempfile
import unittest
from unittest.mock import patch

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

import education_release_backup as backup


CREATED = "2026-10-25T08:00:00.123456Z"
TARGET = "edu_restore_drill_20261025_012345abcdef"
DEFAULTS = backup.SchemaDefaults("utf8mb4", "utf8mb4_unicode_ci")
SQL = (
    "/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;\n"
    "/*!50503 SET NAMES utf8mb4 */;\n"
    "/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;\n"
    "CREATE TABLE `scores` (`id` bigint NOT NULL, `score` decimal(10,2), "
    "`update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, "
    "PRIMARY KEY (`id`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;\n"
    "INSERT INTO `scores` VALUES (1,0.00,'2026-10-25 00:00:00'),(2,99.50,'2026-10-25 00:00:00');\n"
    "CREATE TABLE `users` (`id` bigint NOT NULL, `name` varchar(255), `blob` longblob, "
    "PRIMARY KEY (`id`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;\n"
    "INSERT INTO `users` VALUES (1,'合成私有值-private-row-not-for-report',0xA0BC);\n"
    "/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;\n"
).encode()


class FakeClient:
    def __init__(self, *, changed=False, mismatch=False, exists=False, defaults_mismatch=False, defaults_changed=False, dump=SQL, case_mode=0):
        self.calls = []
        self.changed, self.mismatch, self.exists = changed, mismatch, exists
        self.source_fingerprints = 0
        self.dump_bytes = dump
        self.created = []
        self.created_defaults = []
        self.defaults_mismatch, self.defaults_changed = defaults_mismatch, defaults_changed
        self.source_defaults_reads = 0
        self.identifier_case_mode = case_mode

    def case_mode(self):
        return self.identifier_case_mode

    def metadata(self, schema):
        self.calls.append(("metadata", schema))
        return ("scores", "users")

    def fingerprint(self, schema, names):
        self.calls.append(("fingerprint", schema))
        if schema == backup.SOURCE_DATABASE:
            self.source_fingerprints += 1
        changed = self.changed and schema == backup.SOURCE_DATABASE and self.source_fingerprints > 1
        mismatch = self.mismatch and schema != backup.SOURCE_DATABASE
        return backup.Fingerprint((("scores", 2, 123), ("users", 1, 987 if changed or mismatch else 456)))

    def schema_defaults(self, schema):
        self.calls.append(("defaults", schema))
        if schema == backup.SOURCE_DATABASE:
            self.source_defaults_reads += 1
        if (self.defaults_mismatch and schema != backup.SOURCE_DATABASE
                or self.defaults_changed and schema == backup.SOURCE_DATABASE and self.source_defaults_reads > 1):
            return backup.SchemaDefaults("utf8mb4", "utf8mb4_0900_ai_ci")
        return DEFAULTS

    def dump(self):
        self.calls.append(("dump", backup.SOURCE_DATABASE))
        return self.dump_bytes

    def schema_exists(self, schema):
        self.calls.append(("exists", schema))
        return self.exists

    def create_schema(self, schema, character_set, collation):
        backup._safe_schema(schema)
        defaults = backup.SchemaDefaults(character_set, collation)
        self.calls.append(("create", schema))
        self.created.append(schema)
        self.created_defaults.append(defaults)

    def import_dump(self, schema, plaintext):
        backup._safe_schema(schema)
        self.calls.append(("import", schema))
        if plaintext != self.dump_bytes:
            raise AssertionError("fake import not the authenticated source dump")


class CryptoTests(unittest.TestCase):
    def setUp(self):
        self.key = os.urandom(32)

    def test_roundtrip_fresh_nonce_and_ciphertext_not_plaintext(self):
        first = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        second = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        self.assertNotEqual(first, second)
        self.assertNotIn(b"private-row-not-for-report", first)
        plaintext, header = backup.decrypt_backup(first, self.key)
        self.assertEqual(plaintext, SQL)
        self.assertEqual(header["sourceDatabase"], backup.SOURCE_DATABASE)
        self.assertEqual(header["plainSize"], len(SQL))
        self.assertEqual(header["plainSha256"], backup.hashlib.sha256(SQL).hexdigest())
        self.assertEqual(header["defaultCharset"], "utf8mb4")
        self.assertEqual(header["defaultCollation"], "utf8mb4_unicode_ci")

    def test_wrong_key_and_ciphertext_nonce_tamper_fail_closed(self):
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        with self.assertRaisesRegex(backup.BackupError, "AUTHENTICATION_FAILED"):
            backup.decrypt_backup(envelope, os.urandom(32))
        header_length = struct.unpack(">I", envelope[len(backup.MAGIC):len(backup.MAGIC) + 4])[0]
        nonce_start = len(backup.MAGIC) + 4 + header_length
        for offset in (nonce_start, len(envelope) - 1):
            tampered = bytearray(envelope)
            tampered[offset] ^= 1
            with self.subTest(offset=offset), self.assertRaisesRegex(backup.BackupError, "AUTHENTICATION_FAILED"):
                backup.decrypt_backup(bytes(tampered), self.key)

    def test_valid_header_tamper_is_also_authenticated(self):
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        tampered = envelope.replace(CREATED.encode(), CREATED.replace("08:00", "09:00").encode(), 1)
        self.assertNotEqual(tampered, envelope)
        with self.assertRaisesRegex(backup.BackupError, "AUTHENTICATION_FAILED"):
            backup.decrypt_backup(tampered, self.key)

    def test_bounded_header_and_payload_and_truncation(self):
        with self.assertRaisesRegex(backup.BackupError, "PLAINTEXT_SIZE_LIMIT"):
            backup.encrypt_backup(b"12345", self.key, CREATED, schema_defaults=DEFAULTS, max_bytes=4)
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        with self.assertRaisesRegex(backup.BackupError, "PLAINTEXT_SIZE_LIMIT"):
            backup.decrypt_backup(envelope, self.key, max_bytes=4)
        for value in (b"", b"wrong-magic" + envelope, envelope[:len(backup.MAGIC) + 2], envelope[:-1]):
            with self.subTest(length=len(value)), self.assertRaises(backup.BackupError):
                backup.decrypt_backup(value, self.key)
        for length in (0, backup.MAX_HEADER_BYTES + 1, 2**32 - 1):
            value = backup.MAGIC + struct.pack(">I", length) + b"x" * 50
            with self.subTest(header_length=length), self.assertRaisesRegex(backup.BackupError, "HEADER_SIZE_LIMIT"):
                backup.decrypt_backup(value, self.key)

    def test_invalid_key_size_and_created_time_are_rejected(self):
        for key in (b"", b"1" * 16, b"1" * 33):
            with self.subTest(length=len(key)), self.assertRaisesRegex(backup.BackupError, "INVALID_BACKUP_KEY"):
                backup.encrypt_backup(SQL, key, CREATED, schema_defaults=DEFAULTS)
        with self.assertRaisesRegex(backup.BackupError, "INVALID_ENVELOPE_HEADER"):
            backup.encrypt_backup(SQL, self.key, "2026-02-31T08:00:00.123456Z", schema_defaults=DEFAULTS)

    def test_sha_is_checked_after_authentication_before_any_db_call(self):
        header = {"formatVersion": 1, "algorithm": "AES-256-GCM", "sourceDatabase": backup.SOURCE_DATABASE,
                  "createdAt": CREATED, "plainSize": len(SQL), "plainSha256": "0" * 64, **DEFAULTS.summary()}
        encoded = backup.canonical_json(header)
        prefix = backup.MAGIC + struct.pack(">I", len(encoded)) + encoded
        nonce = os.urandom(12)
        forged = prefix + nonce + AESGCM(self.key).encrypt(nonce, SQL, prefix)
        client = FakeClient()
        with self.assertRaisesRegex(backup.BackupError, "PLAINTEXT_HASH_MISMATCH"):
            backup.restore_authenticated(forged, self.key, client, TARGET)
        self.assertEqual(client.calls, [])

    def test_cross_source_and_unknown_header_fields_rejected(self):
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        start = len(backup.MAGIC) + 4
        size = struct.unpack(">I", envelope[len(backup.MAGIC):start])[0]
        header = json.loads(envelope[start:start + size])
        for changes in ({"sourceDatabase": "mysql"}, {"formatVersion": True}, {"plainSize": True},
                        {"algorithm": "none"}, {"unapproved": "field"}):
            bad = dict(header, **changes)
            encoded = backup.canonical_json(bad)
            value = backup.MAGIC + struct.pack(">I", len(encoded)) + encoded + b"x" * 28
            with self.subTest(changes=changes), self.assertRaisesRegex(backup.BackupError, "INVALID_ENVELOPE_HEADER"):
                backup.decrypt_backup(value, self.key)

    def test_duplicate_header_keys_rejected_even_with_same_value(self):
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        start = len(backup.MAGIC) + 4
        size = struct.unpack(">I", envelope[len(backup.MAGIC):start])[0]
        raw = envelope[start:start + size]
        duplicate = raw[:-1] + b',"formatVersion":1}'
        value = backup.MAGIC + struct.pack(">I", len(duplicate)) + duplicate + envelope[start + size:]
        with self.assertRaisesRegex(backup.BackupError, "NONCANONICAL_ENVELOPE_HEADER"):
            backup.decrypt_backup(value, self.key)

    def test_schema_defaults_are_authenticated_and_unsafe_defaults_rejected(self):
        envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)
        tampered = envelope.replace(b"utf8mb4_unicode_ci", b"utf8mb4_0900_ai_ci", 1)
        with self.assertRaisesRegex(backup.BackupError, "AUTHENTICATION_FAILED"):
            backup.decrypt_backup(tampered, self.key)
        for character_set, collation in (("latin1", "latin1_swedish_ci"), ("utf8mb3", "utf8mb3_general_ci"),
                                         ("utf8mb4;SELECT", "utf8mb4_unicode_ci"),
                                         ("utf8mb4", "utf8mb4_unicode_ci;DROP DATABASE source"),
                                         ("utf8mb4", "utf8mb4_`unsafe`"), ("utf8mb4", "latin1_swedish_ci"),
                                         ("utf8mb4", "utf8mb4_" + "x" * 57)):
            with self.subTest(character_set=character_set, collation=collation), self.assertRaisesRegex(
                    backup.BackupError, "UNSUPPORTED_SCHEMA_DEFAULTS"):
                backup.SchemaDefaults(character_set, collation)


class SqlGuardTests(unittest.TestCase):
    def test_deferred_identifier_resolution_accepts_mixed_insert_case_only_when_supported(self):
        sql = (b'CREATE TABLE `QRTZ_JOB` (`id` int) ENGINE=InnoDB;'
               b'INSERT INTO `qrtz_job` VALUES (1);')
        for mode in (1, 2):
            self.assertEqual(backup.validate_dump(sql, case_mode=mode), {'qrtz_job'})
        with self.assertRaisesRegex(backup.BackupError, 'DUMP_UNSUPPORTED_SQL'):
            backup.validate_dump(sql, case_mode=0)

    def test_case_sensitive_reference_must_exist_at_insert_not_only_at_end(self):
        sql = (b'CREATE TABLE `Scores` (`id` int) ENGINE=InnoDB;'
               b'INSERT INTO `scores` VALUES (1);'
               b'CREATE TABLE `scores` (`id` int) ENGINE=InnoDB;')
        with self.assertRaisesRegex(backup.BackupError, 'DUMP_UNSUPPORTED_SQL'):
            backup.validate_dump(sql, case_mode=0)
        for mode in (1, 2):
            with self.assertRaisesRegex(backup.BackupError, 'DUMP_DUPLICATE_TABLE'):
                backup.validate_dump(sql, case_mode=mode)

    def test_session_mode_cannot_be_changed_to_disable_quote_escaping(self):
        for change in (b"SET SQL_MODE='NO_BACKSLASH_ESCAPES';",
                       b"SET @OLD_SQL_MODE='NO_BACKSLASH_ESCAPES';",
                       b'SET SQL_MODE=@@GLOBAL.SQL_MODE;',
                       b"SET @SAVED_SQL_MODE=CONCAT('NO_BACKSLASH_ESCAPES');"):
            with self.subTest(change=change), self.assertRaises(backup.BackupError):
                backup.validate_dump(SQL + change)
    def test_realistic_bare_innodb_dump_is_supported(self):
        self.assertEqual(backup.validate_dump(SQL, ("users", "scores")), {"users", "scores"})
        foreign = ("CREATE TABLE `a` (`id` int PRIMARY KEY) ENGINE=InnoDB;"
                   "CREATE TABLE `b` (`id` int, FOREIGN KEY (`id`) REFERENCES `a` (`id`) ON DELETE CASCADE ON UPDATE RESTRICT) ENGINE=InnoDB;").encode()
        self.assertEqual(backup.validate_dump(foreign), {"a", "b"})

    def test_private_strings_are_not_mistaken_for_commands(self):
        sql = (r"CREATE TABLE `test` (`name` text, `value` decimal(9,2)) ENGINE=InnoDB;"
               r"INSERT INTO `test` VALUES ('USE `ruoyi-vue-pro`; DROP DATABASE real; SOURCE private.sql; a.b; \\!not-a-command',1.23),"
               r"('quote\'still-string',0.50),('double''quote',1e-2);").encode()
        self.assertEqual(backup.validate_dump(sql), {"test"})

    def test_use_database_ddl_and_client_commands_never_allowed(self):
        attacks = ["USE `ruoyi-vue-pro`;", "CREATE DATABASE `other`;", "DROP DATABASE `other`;",
                   "DROP TABLE `scores`;", "SOURCE /private/path.sql;", r"\! dangerous",
                   r"\. /private/file", "DELIMITER $$", "SYSTEM uname;", "LOAD DATA LOCAL INFILE 'secret' INTO TABLE scores;",
                   "SELECT 1 INTO OUTFILE '/private/file';", "SET GLOBAL sql_mode='x';",
                   "PREPARE s FROM 'DROP DATABASE x';", "/*!50000 USE `ruoyi-vue-pro` */;"]
        for attack in attacks:
            with self.subTest(attack=attack), self.assertRaises(backup.BackupError):
                backup.validate_dump(SQL + attack.encode())

    def test_qualified_identifiers_are_rejected_and_table_manifest_is_exact(self):
        for reference in ("`ruoyi-vue-pro`.`scores`", "other.scores", "`other`.scores"):
            with self.subTest(reference=reference), self.assertRaises(backup.BackupError):
                backup.validate_dump((f"CREATE TABLE {reference} (`id` int) ENGINE=InnoDB;").encode())
        with self.assertRaisesRegex(backup.BackupError, "MANIFEST_MISMATCH"):
            backup.validate_dump(SQL, ("users", "scores", "missing"))
        with self.assertRaisesRegex(backup.BackupError, "MANIFEST_MISMATCH"):
            backup.validate_dump(b"SET NAMES utf8mb4;")

    def test_no_insert_into_missing_table_or_nonstandard_sql_modes(self):
        for extra in ("INSERT INTO `unknown` VALUES (1);", "SET SQL_MODE='NO_BACKSLASH_ESCAPES';",
                      "SET SQL_MODE=CONCAT('NO_BACKSLASH_ESCAPES');", "SET @custom=LOAD_FILE('/private/data');",
                      "CREATE TABLE IF NOT EXISTS `other` (`id` int);", "CREATE TABLE `like` LIKE `scores`;",
                      "CREATE TABLE `external` (`id` int) TABLESPACE shared;"):
            with self.subTest(extra=extra), self.assertRaises(backup.BackupError):
                backup.validate_dump(SQL + extra.encode())

    def test_unterminated_or_invalid_encoding_and_duplicate_tables_fail(self):
        for extra in (b"INSERT INTO `scores` VALUES ('unterminated);", b"/* unclosed", b"SET NAMES utf8mb4", b"\x00", b"\xff"):
            with self.subTest(extra=extra), self.assertRaises(backup.BackupError):
                backup.validate_dump(SQL + extra)
        with self.assertRaisesRegex(backup.BackupError, "DUPLICATE_TABLE"):
            backup.validate_dump(SQL + b"CREATE TABLE `scores` (`id` int);")

    def test_external_table_locations_connections_and_non_innodb_are_denied(self):
        clauses = ["ENGINE=InnoDB DATA DIRECTORY='/outside/data'", "ENGINE=InnoDB INDEX DIRECTORY='/outside/index'",
                   "ENGINE=FEDERATED CONNECTION='mysql://private:secret@remote/db/table'", "ENGINE=MyISAM",
                   "ENGINE=InnoDB CONNECTION='private'", "ENGINE=InnoDB TABLESPACE external_space",
                   "ENGINE=InnoDB SECONDARY_ENGINE=RAPID", "ENGINE=InnoDB ENCRYPTION='Y'", ""]
        for clause in clauses:
            value = f"CREATE TABLE `outside` (`id` bigint) {clause};".encode()
            with self.subTest(clause=clause), self.assertRaises(backup.BackupError):
                backup.validate_dump(value)

    def test_insert_functions_expressions_and_identifiers_are_denied(self):
        for value in ("SLEEP(1)", "sys_exec('command')", "LOAD_FILE('/private/data')", "UUID()",
                      "CONCAT('a','b')", "@private_variable", "`private_column`", "NULL(1)", "_binary SLEEP(1)"):
            sql = ("CREATE TABLE `test` (`value` text) ENGINE=InnoDB;"
                   f"INSERT INTO `test` VALUES ({value});").encode()
            with self.subTest(value=value), self.assertRaises(backup.BackupError):
                backup.validate_dump(sql)

    def test_keyword_strings_and_native_blob_bit_charset_literals_remain_data(self):
        sql = ("CREATE TABLE `test` (`value` text, `n` decimal(8,2)) ENGINE=InnoDB "
               "COMMENT='DATA DIRECTORY CONNECTION ENGINE=FEDERATED SLEEP(1)';"
               "INSERT INTO `test` VALUES ('SLEEP(1) DATA DIRECTORY ENGINE=FEDERATED',NULL),"
               "(_binary'CONNECTION=private',-1.50),(X'ABCD',0xA0BC),(B'0101',0b01),"
               "(N'合成文本',1e-2),(_utf8mb4'目录 DIRECTORY',+1.25);").encode()
        self.assertEqual(backup.validate_dump(sql), {"test"})


class PrivateStorageTests(unittest.TestCase):
    def setUp(self):
        # Resolve the system temporary root so platform /var -> /private/var is not a test path symlink.
        self.temp = tempfile.TemporaryDirectory()
        self.base = Path(self.temp.name).resolve()
        self.directory = self.base / "backups"

    def tearDown(self):
        self.temp.cleanup()

    def test_key_and_artifact_private_and_existing_key_reused(self):
        with backup.PrivateDirectory(self.directory) as private:
            first = private.key()
            self.assertEqual(len(first), 32)
            private.write_new("one.edubak", b"encrypted-only")
            self.assertEqual(private.read("one.edubak", 100), b"encrypted-only")
        with backup.PrivateDirectory(self.directory) as private:
            self.assertTrue(backup.hmac.compare_digest(private.key(), first))
        self.assertEqual(stat.S_IMODE(self.directory.stat().st_mode), 0o700)
        for name in (backup.KEY_NAME, "one.edubak"):
            self.assertEqual(stat.S_IMODE((self.directory / name).stat().st_mode), 0o600)

    def test_symlink_directory_and_parent_are_rejected(self):
        target = self.base / "actual"
        target.mkdir(mode=0o700)
        link = self.base / "linked"
        link.symlink_to(target, target_is_directory=True)
        for path in (link, link / "child"):
            with self.subTest(path=path), self.assertRaisesRegex(backup.BackupError, "SYMLINK"):
                with backup.PrivateDirectory(path):
                    pass

    def test_unsafe_directory_permissions_and_owner_rejected(self):
        self.directory.mkdir(mode=0o755)
        self.directory.chmod(0o755)
        with self.assertRaisesRegex(backup.BackupError, "PERMISSIONS"):
            with backup.PrivateDirectory(self.directory):
                pass
        self.directory.chmod(0o700)
        with patch.object(backup.os, "getuid", return_value=os.getuid() + 1):
            with self.assertRaisesRegex(backup.BackupError, "PERMISSIONS"):
                with backup.PrivateDirectory(self.directory):
                    pass

    def test_symlink_hardlink_and_unsafe_file_permissions_rejected(self):
        with backup.PrivateDirectory(self.directory) as private:
            private.write_new("original.bin", b"private")
            (self.directory / "linked.bin").symlink_to(self.directory / "original.bin")
            with self.assertRaises(backup.BackupError):
                private.read("linked.bin", 100)
            os.link(self.directory / "original.bin", self.directory / "hard.bin")
            with self.assertRaisesRegex(backup.BackupError, "PERMISSIONS"):
                private.read("hard.bin", 100)
            private.write_new("world.bin", b"private")
            (self.directory / "world.bin").chmod(0o644)
            with self.assertRaisesRegex(backup.BackupError, "PERMISSIONS"):
                private.read("world.bin", 100)

    def test_no_overwrite_no_traversal_and_file_bounds(self):
        with backup.PrivateDirectory(self.directory) as private:
            private.write_new("existing.bin", b"retained")
            with self.assertRaises(FileExistsError):
                private.write_new("existing.bin", b"replacement")
            self.assertEqual(private.read("existing.bin", 20), b"retained")
            with self.assertRaisesRegex(backup.BackupError, "SIZE_LIMIT"):
                private.read("existing.bin", 2)
            for name in ("../outside", "/absolute", "a/b", ".."):
                with self.subTest(name=name), self.assertRaisesRegex(backup.BackupError, "UNSAFE_ARTIFACT_NAME"):
                    private.write_new(name, b"x")

    def test_invalid_existing_key_is_not_overwritten(self):
        with backup.PrivateDirectory(self.directory) as private:
            private.write_new(backup.KEY_NAME, b"invalid")
            with self.assertRaisesRegex(backup.BackupError, "INVALID_BACKUP_KEY"):
                private.key()
            self.assertEqual(private.read(backup.KEY_NAME, 32), b"invalid")

    def test_repository_path_is_denied_before_creating_key_or_directory(self):
        candidate = backup.REPOSITORY_DIRECTORY / "unit-backup-must-not-be-created"
        self.assertFalse(candidate.exists())
        with self.assertRaisesRegex(backup.BackupError, "INSIDE_REPOSITORY"):
            with backup.PrivateDirectory(candidate):
                pass
        self.assertFalse(candidate.exists())


class RestoreOrchestrationTests(unittest.TestCase):
    def setUp(self):
        self.key = os.urandom(32)
        self.envelope = backup.encrypt_backup(SQL, self.key, CREATED, schema_defaults=DEFAULTS)

    def test_failed_auth_and_failed_sql_never_query_or_create_database(self):
        for value, key in ((self.envelope, os.urandom(32)), (self.envelope[:-1], self.key),
                           (backup.encrypt_backup(SQL + b"USE `ruoyi-vue-pro`;", self.key, CREATED, schema_defaults=DEFAULTS), self.key)):
            client = FakeClient()
            with self.subTest(length=len(value)), self.assertRaises(backup.BackupError):
                backup.restore_authenticated(value, key, client, TARGET)
            self.assertEqual(client.calls, [])

    def test_restore_defers_case_policy_without_changing_authenticated_bytes(self):
        sql = (b'CREATE TABLE `QRTZ_JOB` (`id` int) ENGINE=InnoDB;'
               b'INSERT INTO `qrtz_job` VALUES (1);')
        envelope = backup.encrypt_backup(sql, self.key, CREATED, schema_defaults=DEFAULTS)
        for mode in (1, 2):
            client = FakeClient(dump=sql, case_mode=mode)
            _header, names = backup.restore_authenticated(envelope, self.key, client, TARGET)
            self.assertEqual(names, {'qrtz_job'})
            self.assertEqual(client.calls[-1], ('import', TARGET))
        client = FakeClient(dump=sql, case_mode=0)
        with self.assertRaisesRegex(backup.BackupError, 'DUMP_UNSUPPORTED_SQL'):
            backup.restore_authenticated(envelope, self.key, client, TARGET)
        self.assertEqual(client.calls, [])

    def test_target_prefix_and_existing_schema_fail_without_create_or_import(self):
        for target in (backup.SOURCE_DATABASE, "mysql", "edu_restore_drill_20261025_invalid", TARGET + ";DROP DATABASE x;"):
            client = FakeClient()
            with self.subTest(target=target), self.assertRaisesRegex(backup.BackupError, "UNSAFE_RESTORE_SCHEMA"):
                backup.restore_authenticated(self.envelope, self.key, client, target)
            self.assertEqual(client.calls, [])
        existing = FakeClient(exists=True)
        with self.assertRaisesRegex(backup.BackupError, "ALREADY_EXISTS"):
            backup.restore_authenticated(self.envelope, self.key, existing, TARGET)
        self.assertEqual(existing.calls, [("exists", TARGET)])

    def test_restore_stages_and_import_are_only_after_authentication(self):
        client, stages = FakeClient(), []
        header, names = backup.restore_authenticated(self.envelope, self.key, client, TARGET, on_stage=stages.append)
        self.assertEqual(names, {"users", "scores"})
        self.assertEqual(header["plainSize"], len(SQL))
        self.assertEqual(client.calls, [("exists", TARGET), ("create", TARGET), ("import", TARGET)])
        self.assertEqual(client.created_defaults, [DEFAULTS])
        self.assertEqual(stages, ["authenticate-backup", "validate-authenticated-sql", "restore-schema-existence",
                                  "create-isolated-schema", "import-isolated-schema"])

    def test_success_retains_encrypted_artifact_key_target_and_whitelisted_report(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory).resolve() / "backups"
            client = FakeClient()
            report = backup.run_release_drill(directory=root, client=client,
                environment={"EDU_ALLOW_BACKUP_RESTORE": "1", "MYSQL_PWD": "never-report-password"})
            self.assertEqual(report["status"], "PASSED")
            self.assertEqual(report["sourceBefore"], report["sourceAfter"])
            self.assertEqual(report["sourceBefore"], report["restored"])
            self.assertEqual(report["sourceBefore"]["tableCount"], 2)
            self.assertEqual(report["sourceBefore"]["rowCount"], 3)
            self.assertEqual(report["sourceBefore"]["defaultCharset"], "utf8mb4")
            self.assertEqual(report["sourceBefore"]["defaultCollation"], "utf8mb4_unicode_ci")
            self.assertEqual(len(client.created), 1)
            self.assertRegex(client.created[0], backup.TARGET_PATTERN)
            with backup.PrivateDirectory(root) as private:
                key = private.key()
                envelope = private.read(Path(report["backupPath"]).name, backup.MAX_ENVELOPE_BYTES)
                plaintext, _header = backup.decrypt_backup(envelope, key)
                self.assertEqual(plaintext, SQL)
                self.assertEqual(json.loads(private.read(Path(report["reportPath"]).name, 100000)), report)
            self.assertEqual(len(list(root.iterdir())), 3)
            serialized = json.dumps(report)
            for private_value in ("never-report-password", "private-row-not-for-report", "CREATE TABLE", key.hex()):
                self.assertNotIn(private_value, serialized)

    def test_source_change_and_restore_mismatch_are_failures_with_artifacts_retained(self):
        for changes, expected in (({"changed": True}, "SOURCE_CHANGED_DURING_DRILL"),
                                  ({"mismatch": True}, "RESTORE_FINGERPRINT_MISMATCH")):
            with self.subTest(changes=changes), tempfile.TemporaryDirectory() as directory:
                root = Path(directory).resolve() / "backups"
                client = FakeClient(**changes)
                report = backup.run_release_drill(directory=root, client=client,
                    environment={"EDU_ALLOW_BACKUP_RESTORE": "1", "MYSQL_PWD": "private"})
                self.assertEqual(report["status"], "FAILED")
                self.assertEqual(report["errorType"], expected)
                self.assertTrue(Path(report["backupPath"]).exists())
                self.assertTrue(Path(report["keyPath"]).exists())
                self.assertTrue(Path(report["reportPath"]).exists())
                self.assertEqual(len(client.created), 1)
                self.assertFalse(any(call[0] in {"drop", "delete", "overwrite"} for call in client.calls))

    def test_gate_and_missing_password_create_nothing(self):
        for environment, expected in (({}, "EXPLICIT_APPROVAL_REQUIRED"),
                                      ({"EDU_ALLOW_BACKUP_RESTORE": "1"}, "MYSQL_PASSWORD_REQUIRED")):
            with self.subTest(expected=expected), tempfile.TemporaryDirectory() as directory:
                root = Path(directory).resolve() / "not-created"
                client = FakeClient()
                report = backup.run_release_drill(directory=root, client=client, environment=environment)
                self.assertEqual(report["errorType"], expected)
                self.assertFalse(root.exists())
                self.assertEqual(client.calls, [])

    def test_source_or_restored_default_drift_is_not_reported_as_success(self):
        for options, expected in (({"defaults_mismatch": True}, "RESTORE_SCHEMA_DEFAULTS_MISMATCH"),
                                   ({"defaults_changed": True}, "SOURCE_CHANGED_DURING_DRILL")):
            with self.subTest(options=options), tempfile.TemporaryDirectory() as directory:
                client = FakeClient(**options)
                report = backup.run_release_drill(directory=Path(directory).resolve() / "backups", client=client,
                    environment={"EDU_ALLOW_BACKUP_RESTORE": "1", "MYSQL_PWD": "private"})
                self.assertEqual(report["status"], "FAILED")
                self.assertEqual(report["errorType"], expected)
                self.assertTrue(Path(report["backupPath"]).exists())
                self.assertTrue(Path(report["reportPath"]).exists())
                self.assertEqual(client.created_defaults, [DEFAULTS])

    def test_invalid_authenticated_schema_defaults_cannot_create_database(self):
        start = len(backup.MAGIC) + 4
        size = struct.unpack(">I", self.envelope[len(backup.MAGIC):start])[0]
        header = json.loads(self.envelope[start:start + size])
        header["defaultCollation"] = "utf8mb4_unicode_ci;CREATE DATABASE unsafe"
        encoded = backup.canonical_json(header)
        prefix = backup.MAGIC + struct.pack(">I", len(encoded)) + encoded
        nonce = os.urandom(12)
        forged = prefix + nonce + AESGCM(self.key).encrypt(nonce, SQL, prefix)
        client = FakeClient()
        with self.assertRaisesRegex(backup.BackupError, "UNSUPPORTED_SCHEMA_DEFAULTS"):
            backup.restore_authenticated(forged, self.key, client, TARGET)
        self.assertEqual(client.calls, [])

    def test_raw_exception_message_never_enters_failure_report(self):
        class Failing(FakeClient):
            def dump(self):
                raise RuntimeError("password private-personal-row SELECT * FROM sensitive")
        with tempfile.TemporaryDirectory() as directory:
            report = backup.run_release_drill(directory=Path(directory).resolve() / "backups", client=Failing(),
                environment={"EDU_ALLOW_BACKUP_RESTORE": "1", "MYSQL_PWD": "private-password"})
            self.assertEqual(report["stage"], "single-transaction-dump")
            self.assertEqual(report["errorType"], "RuntimeError")
            self.assertNotIn("private-personal-row", json.dumps(report))
            self.assertNotIn("private-password", json.dumps(report))

    def test_unsupported_preflight_never_dumps_or_creates_database(self):
        class Unsupported(FakeClient):
            def metadata(self, schema):
                self.calls.append(("metadata", schema))
                raise backup.BackupError("UNSUPPORTED_DATABASE_OBJECTS")
        with tempfile.TemporaryDirectory() as directory:
            client = Unsupported()
            report = backup.run_release_drill(directory=Path(directory).resolve() / "backups", client=client,
                environment={"EDU_ALLOW_BACKUP_RESTORE": "1", "MYSQL_PWD": "private"})
            self.assertEqual(report["stage"], "source-preflight")
            self.assertEqual(report["errorType"], "UNSUPPORTED_DATABASE_OBJECTS")
            self.assertEqual(client.calls, [("metadata", backup.SOURCE_DATABASE)])
            self.assertEqual(client.created, [])


class CliTests(unittest.TestCase):
    def client(self, output, *, case_mode=0):
        class Runner:
            def __init__(self):
                self.calls = []
            def run(self, arguments, **options):
                self.calls.append((arguments, options))
                if options.get('input_data', b'').strip() == b'SELECT @@lower_case_table_names;':
                    return case_mode if isinstance(case_mode, bytes) else str(case_mode).encode() + b'\n'
                return output
        runner = Runner()
        with patch.object(backup.MySqlClient, "_cli", side_effect=lambda name: "/fixed/" + name):
            client = backup.MySqlClient(runner)
        return client, runner

    def test_dump_fixed_connection_bare_source_and_safe_flags(self):
        client, runner = self.client(SQL)
        self.assertEqual(client.dump(), SQL)
        args = runner.calls[0][0]
        self.assertEqual(args[1:3], ["--no-defaults", "--no-login-paths"])
        for flag in ("--host=127.0.0.1", "--port=3306", "--protocol=TCP", "--ssl-mode=REQUIRED", "--single-transaction", "--hex-blob",
                     "--skip-comments", "--set-gtid-purged=OFF", "--no-tablespaces", "--skip-add-drop-table",
                     "--skip-add-locks", "--skip-disable-keys", "--routines", "--events", "--triggers"):
            self.assertIn(flag, args)
        self.assertEqual(args[-1], backup.SOURCE_DATABASE)
        self.assertNotIn("--databases", args)
        self.assertNotIn("--ssl-mode=DISABLED", args)
        self.assertNotIn('--connect-timeout=5', args)
        self.assertFalse(any("password" in value.lower() for value in args))

    def test_server_identifier_policy_is_strict_and_cached(self):
        for mode in (0, 1, 2):
            client, runner = self.client(b'unused', case_mode=mode)
            self.assertEqual(client.case_mode(), mode)
            self.assertEqual(client.case_mode(), mode)
            self.assertEqual(len(runner.calls), 1)
        for response in (b'', b'3', b'-1', b'true', b'1.0', b'2\n0', b'NULL'):
            client, _runner = self.client(b'unused', case_mode=response)
            with self.subTest(response=response), self.assertRaisesRegex(backup.BackupError, 'UNSUPPORTED_IDENTIFIER_CASE_MODE'):
                client.case_mode()

    def test_mixed_case_checksum_spelling_matches_case_insensitive_server_only(self):
        output = b'ROWCOUNT:0:4\nruoyi-vue-pro.qrtz_triggers\t1234\n'
        for mode in (1, 2):
            client, _runner = self.client(output, case_mode=mode)
            result = client.fingerprint(backup.SOURCE_DATABASE, ('QRTZ_TRIGGERS',))
            self.assertEqual(result.tables, (('qrtz_triggers', 4, 1234),))
        client, _runner = self.client(output, case_mode=0)
        with self.assertRaisesRegex(backup.BackupError, 'INVALID_FINGERPRINT_RESPONSE'):
            client.fingerprint(backup.SOURCE_DATABASE, ('QRTZ_TRIGGERS',))

    def test_checksum_identity_is_not_replaced_with_position_or_suffix(self):
        for identity in ('other.qrtz_triggers', 'ruoyi-vue-pro.some_other_table', 'qrtz_triggers'):
            output = ('ROWCOUNT:0:4\n' + identity + '\t1234\n').encode()
            client, _runner = self.client(output, case_mode=2)
            with self.subTest(identity=identity), self.assertRaisesRegex(backup.BackupError, 'INVALID_FINGERPRINT_RESPONSE'):
                client.fingerprint(backup.SOURCE_DATABASE, ('QRTZ_TRIGGERS',))

    def test_case_folding_collisions_are_rejected_before_fingerprint_sql(self):
        client, runner = self.client(b'unused', case_mode=2)
        with self.assertRaisesRegex(backup.BackupError, 'INVALID_FINGERPRINT_MANIFEST'):
            client.fingerprint(backup.SOURCE_DATABASE, ('Scores', 'scores'))
        self.assertEqual(len(runner.calls), 1)  # only the bounded policy query

    def test_case_folding_metadata_is_ordered_and_collision_safe(self):
        good = {'tables': [{'name': 'QRTZ_TRIGGERS', 'engine': 'InnoDB'}, {'name': 'scores', 'engine': 'InnoDB'}],
                'views': 0, 'triggers': 0, 'routines': 0, 'events': 0}
        client, _runner = self.client(json.dumps(good).encode(), case_mode=2)
        self.assertEqual(client.metadata(backup.SOURCE_DATABASE), ('qrtz_triggers', 'scores'))
        good['tables'] = [{'name': 'Scores', 'engine': 'InnoDB'}, {'name': 'scores', 'engine': 'InnoDB'}]
        client, _runner = self.client(json.dumps(good).encode(), case_mode=2)
        with self.assertRaisesRegex(backup.BackupError, 'INVALID_DATABASE_METADATA'):
            client.metadata(backup.SOURCE_DATABASE)

    def test_unsafe_authenticated_dump_never_queries_real_client_policy(self):
        key = os.urandom(32)
        bad = backup.encrypt_backup(SQL + b'USE `ruoyi-vue-pro`;', key, CREATED, schema_defaults=DEFAULTS)
        client, runner = self.client(b'unused', case_mode=2)
        with self.assertRaisesRegex(backup.BackupError, 'DUMP_FORBIDDEN_SQL'):
            backup.restore_authenticated(bad, key, client, TARGET)
        self.assertEqual(runner.calls, [])

    def test_metadata_rejects_every_unsupported_object_and_engine(self):
        good = {"tables": [{"name": "scores", "engine": "InnoDB"}], "views": 0, "triggers": 0, "routines": 0, "events": 0}
        client, _runner = self.client(json.dumps(good).encode())
        self.assertEqual(client.metadata(backup.SOURCE_DATABASE), ("scores",))
        for name in ("views", "triggers", "routines", "events"):
            invalid = dict(good, **{name: 1})
            client, _runner = self.client(json.dumps(invalid).encode())
            with self.subTest(name=name), self.assertRaisesRegex(backup.BackupError, "UNSUPPORTED_DATABASE_OBJECTS"):
                client.metadata(backup.SOURCE_DATABASE)
        invalid = dict(good, tables=[{"name": "scores", "engine": "MyISAM"}])
        client, _runner = self.client(json.dumps(invalid).encode())
        with self.assertRaisesRegex(backup.BackupError, "NON_INNODB_TABLE"):
            client.metadata(backup.SOURCE_DATABASE)

    def test_fingerprints_include_all_tables_counts_and_extended_checksums(self):
        client, runner = self.client(b"ROWCOUNT:0:2\nruoyi-vue-pro.scores\t123\nROWCOUNT:1:1\nruoyi-vue-pro.users\t456\n")
        result = client.fingerprint(backup.SOURCE_DATABASE, ("users", "scores"))
        self.assertEqual(result.tables, (("scores", 2, 123), ("users", 1, 456)))
        sql = runner.calls[-1][1]["input_data"].decode()
        self.assertEqual(sql.count("CHECKSUM TABLE"), 2)
        self.assertEqual(sql.count(" EXTENDED;"), 2)
        self.assertIn("COUNT(*)) FROM `ruoyi-vue-pro`.`scores`", sql)
        self.assertEqual(result.summary()["rowCount"], 3)
        self.assertNotIn("scores", json.dumps(result.summary()))
        bad, _runner = self.client(b"ROWCOUNT:0:2\nruoyi-vue-pro.scores\tNULL\n")
        with self.assertRaisesRegex(backup.BackupError, "INVALID_FINGERPRINT_RESPONSE"):
            bad.fingerprint(backup.SOURCE_DATABASE, ("scores",))

    def test_schema_defaults_are_read_from_requested_schema_and_validated(self):
        client, runner = self.client(json.dumps(DEFAULTS.summary()).encode())
        self.assertEqual(client.schema_defaults(backup.SOURCE_DATABASE), DEFAULTS)
        sql = runner.calls[0][1]["input_data"].decode()
        self.assertIn("DEFAULT_CHARACTER_SET_NAME", sql)
        self.assertIn("DEFAULT_COLLATION_NAME", sql)
        self.assertIn("schema_name='ruoyi-vue-pro'", sql)
        invalid, _runner = self.client(b'{"defaultCharset":"latin1","defaultCollation":"latin1_swedish_ci"}')
        with self.assertRaisesRegex(backup.BackupError, "UNSUPPORTED_SCHEMA_DEFAULTS"):
            invalid.schema_defaults(backup.SOURCE_DATABASE)

    def test_unsafe_create_defaults_do_not_reach_mysql(self):
        client, runner = self.client(b"")
        with self.assertRaisesRegex(backup.BackupError, "UNSUPPORTED_SCHEMA_DEFAULTS"):
            client.create_schema(TARGET, "utf8mb4", "utf8mb4_unicode_ci;DROP DATABASE unsafe")
        self.assertEqual(runner.calls, [])

    def test_no_if_not_exists_drop_or_source_target_import(self):
        client, runner = self.client(b"0\n")
        self.assertFalse(client.schema_exists(TARGET))
        client.create_schema(TARGET, DEFAULTS.character_set, DEFAULTS.collation)
        sql = runner.calls[-1][1]["input_data"].decode()
        self.assertIn("CREATE DATABASE `" + TARGET + "`", sql)
        self.assertNotIn("IF NOT EXISTS", sql)
        self.assertIn("CHARACTER SET `utf8mb4` COLLATE `utf8mb4_unicode_ci`", sql)
        client.import_dump(TARGET, SQL)
        self.assertIn("--database=" + TARGET, runner.calls[-1][0])
        self.assertIn("--local-infile=0", runner.calls[-1][0])
        self.assertIn('--init-command=' + backup.IMPORT_SQL_INIT, runner.calls[-1][0])
        self.assertIn('--skip-reconnect', runner.calls[-1][0])
        for operation in (client.schema_exists, lambda schema: client.create_schema(schema, DEFAULTS.character_set, DEFAULTS.collation),
                          lambda schema: client.import_dump(schema, SQL)):
            before = len(runner.calls)
            with self.assertRaisesRegex(backup.BackupError, "UNSAFE_RESTORE_SCHEMA"):
                operation(backup.SOURCE_DATABASE)
            self.assertEqual(len(runner.calls), before)


class BoundedProcessTests(unittest.TestCase):
    def test_pipe_roundtrip_no_plaintext_temporary_file(self):
        runner = backup.ProcessRunner()
        value = runner.run([sys.executable, "-c", "import sys; v=sys.stdin.buffer.read(); print(len(v))"], input_data=b"x" * 100000, maximum=100)
        self.assertEqual(value.strip(), b"100000")

    def test_stdout_limit_and_stderr_nonzero_are_sanitized(self):
        runner = backup.ProcessRunner()
        with self.assertRaisesRegex(backup.BackupError, "MYSQL_OUTPUT_SIZE_LIMIT"):
            runner.run([sys.executable, "-c", "import sys; sys.stdout.buffer.write(b'x'*1000)"], maximum=10)
        with self.assertRaisesRegex(backup.BackupError, "^MYSQL_COMMAND_FAILED$"):
            runner.run([sys.executable, "-c", "import sys; sys.stderr.write('private password row SQL'); sys.exit(1)"])

    def test_process_timeout_is_bounded(self):
        with self.assertRaisesRegex(backup.BackupError, "MYSQL_COMMAND_TIMEOUT"):
            backup.ProcessRunner().run([sys.executable, "-c", "import time; time.sleep(1)"], timeout=0.05)


if __name__ == "__main__":
    unittest.main()
