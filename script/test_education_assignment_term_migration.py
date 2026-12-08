"""Offline migration guards: synthetic metadata and injected runners only.

No subprocess, database, credential file, model, service or container is used.
Run with: python3 -m unittest discover -s script -p test_education_assignment_term_migration.py
"""

import ast
import contextlib
import copy
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import education_assignment_term_migration as migration


SCHEMA = "edu_term_test_0123abcdef"
PASSWORD = "SYNTHETIC_PASSWORD_NEVER_PRINT_9!"
PRIVATE = "SYNTHETIC_PRIVATE_ROW_NEVER_PRINT"


def config(*, apply=False):
    return migration.Config(SCHEMA, "synthetic_user", PASSWORD, apply)


def metadata(state="ORIGINAL", *, version="9.6.0", engine="InnoDB"):
    names = migration.OLD_COLUMNS if state == "ORIGINAL" else migration.NEW_COLUMNS
    rows = [["server", version], ["table", "BASE TABLE", engine]]
    for ordinal, name in enumerate(names, 1):
        if name in {"main_flag", "deleted"}:
            attributes = ["bit", "bit(1)", "NO", "b'0'", ""]
        elif name in {"start_date", "end_date"}:
            attributes = ["date", "date", "YES", None, ""]
        elif name in {"create_time", "update_time"}:
            attributes = ["datetime", "datetime", "NO", "CURRENT_TIMESTAMP", ""]
        elif name in {"remark", "creator", "updater"}:
            attributes = ["varchar", "varchar(500)", "YES", None, ""]
        elif name in {"role_type", "status"}:
            attributes = ["tinyint", "tinyint", "NO", "0", ""]
        else:
            attributes = ["bigint", "bigint", "YES" if name == "semester_id" else "NO",
                          None, "auto_increment" if name == "id" else ""]
        rows.append(["column", name, *attributes, ordinal])
    indexes = migration.OLD_INDEXES if state == "ORIGINAL" else migration.NEW_INDEXES
    for name, (non_unique, columns) in sorted(indexes.items()):
        for sequence, column in enumerate(columns, 1):
            rows.append(["index", name, int(non_unique), sequence, column, None, "BTREE", "A", "YES", None])
    return rows


def fingerprints(count=2):
    return [["count", count]] + [["row", number, str(number) * 64] for number in range(1, count + 1)]


class ScriptedMysql:
    """An exact protocol script; unplanned queries fail without any network fallback."""

    def __init__(self, steps):
        self.steps = list(steps)
        self.calls = []

    def query(self, sql):
        self.calls.append(sql)
        if not self.steps:
            raise AssertionError("unplanned synthetic query")
        expected, result = self.steps.pop(0)
        if sql != expected:
            raise AssertionError("unexpected synthetic query order")
        if isinstance(result, BaseException):
            raise result
        return copy.deepcopy(result)


def dry_client(state="ORIGINAL", *, rows=None):
    return ScriptedMysql([(migration.METADATA_SQL, metadata(state)),
                          (migration.FINGERPRINT_SQL, fingerprints() if rows is None else rows)])


def apply_client(*, before=None, after=None, after_metadata=None, null_rows=None, ddl_result=None):
    original = metadata()
    initial = fingerprints() if before is None else before
    return ScriptedMysql([
        (migration.METADATA_SQL, original),
        (migration.FINGERPRINT_SQL, initial),
        (migration.METADATA_SQL, original),
        (migration.DDL, [] if ddl_result is None else ddl_result),
        (migration.METADATA_SQL, metadata("NEW") if after_metadata is None else after_metadata),
        (migration.FINGERPRINT_SQL, initial if after is None else after),
        (migration.NULL_COUNT_SQL, [["null_terms", initial[0][1]]] if null_rows is None else null_rows),
    ])


class ConfigAndMysqlTest(unittest.TestCase):
    def test_config_is_dry_by_default_and_only_literal_apply_one_enables_ddl(self):
        for flag in (None, "", "0", "true", "yes", 1):
            with self.subTest(flag=flag):
                environment = {"MYSQL_PWD": PASSWORD}
                if flag is not None:
                    environment["EDU_APPLY_ASSIGNMENT_TERM_MIGRATION"] = flag
                self.assertFalse(migration.config_from_env(environment).apply)
        value = migration.config_from_env({"MYSQL_PWD": PASSWORD,
            "EDU_APPLY_ASSIGNMENT_TERM_MIGRATION": "1"}, ["--schema", SCHEMA])
        self.assertEqual(value.schema, SCHEMA)
        self.assertTrue(value.apply)
        self.assertEqual(value.user, "root")
        self.assertNotIn(PASSWORD, repr(value))

    def test_schema_and_cli_injection_are_rejected_before_client_creation(self):
        bad_schemas = ("", "mysql", "other", "edu_term_test_", "edu_term_test_G1",
                       "edu_term_test_a;DROP DATABASE mysql", "edu_term_test_a`", "--host=example.org",
                       "edu_term_test_a\n", "ruoyi-vue-pro/../../mysql", "edu_term_test_" + "a" * 60)
        for name in bad_schemas:
            with self.subTest(schema=name), self.assertRaises(migration.MigrationFailure):
                migration.config_from_env({"MYSQL_PWD": PASSWORD}, ["--schema", name])
        for arguments in (["--schema"], ["--password", PASSWORD], ["--host", "example.org"],
                          ["--schema", SCHEMA, "--force"], ["--schema=" + SCHEMA]):
            with self.subTest(arguments=arguments), self.assertRaises(migration.MigrationFailure):
                migration.config_from_env({"MYSQL_PWD": PASSWORD}, arguments)
        factory_calls = []
        with contextlib.redirect_stdout(io.StringIO()):
            code = migration.main({"MYSQL_PWD": PASSWORD}, ["--schema", "--execute=DELETE"],
                                  lambda value: factory_calls.append(value))
        self.assertEqual(code, 1)
        self.assertEqual(factory_calls, [])

    def test_missing_password_and_unsafe_user_are_rejected(self):
        for password in (None, "", 123):
            with self.subTest(password_type=type(password).__name__), self.assertRaises(migration.MigrationFailure):
                migration.config_from_env({"MYSQL_PWD": password})
        for user in ("", "--execute=DROP", "a b", "x\ny", "a" * 65, None):
            with self.subTest(user=user), self.assertRaises(migration.MigrationFailure):
                migration.config_from_env({"MYSQL_PWD": PASSWORD, "MYSQL_USER": user})

    def test_command_is_fixed_tcp_with_no_defaults_login_paths_reconnect_or_local_infile(self):
        command = migration.Mysql(config()).command()
        self.assertEqual(command[:3], ["mysql", "--no-defaults", "--no-login-paths"])
        for required in ("--protocol=tcp", "--host=127.0.0.1", "--port=3306", "--skip-reconnect",
                         "--local-infile=0", "--connect-timeout=5", "--database=" + SCHEMA):
            self.assertIn(required, command)
        for forbidden in ("--force", "--reconnect", "--password", "-p", PASSWORD, "--socket"):
            self.assertFalse(any(item == forbidden or item.startswith(forbidden + "=") for item in command))

    def test_password_only_reaches_runner_environment_never_argv_stdin_or_output(self):
        captured = []

        def runner(command, **options):
            captured.append((command, options))
            return SimpleNamespace(returncode=0, stdout='["count",0]\n', stderr=PRIVATE)

        inherited = {"MYSQL_HOST": "203.0.113.7", "MYSQL_TCP_PORT": "9999", "MYSQL_UNIX_PORT": "/private/x",
                     "MYSQL_TEST_LOGIN_FILE": "/private/y", "MYSQL_HOME": "/private/z", "MYSQL_PWD": "old"}
        with patch.dict(os.environ, inherited, clear=True), contextlib.redirect_stdout(io.StringIO()) as output:
            result = migration.Mysql(config(), runner).query(migration.FINGERPRINT_SQL)
        self.assertEqual(result, [["count", 0]])
        self.assertEqual(len(captured), 1)
        command, options = captured[0]
        self.assertEqual(options["env"]["MYSQL_PWD"], PASSWORD)
        self.assertNotIn(PASSWORD, " ".join(command))
        self.assertNotIn(PASSWORD, options["input"])
        self.assertEqual(options["input"], "SET SESSION time_zone='+00:00';\n" + migration.FINGERPRINT_SQL)
        self.assertEqual(options["timeout"], migration.TIMEOUT)
        self.assertFalse(options["check"])
        self.assertNotIn("shell", options)
        for name in inherited:
            if name != "MYSQL_PWD":
                self.assertNotIn(name, options["env"])
        self.assertEqual(output.getvalue(), "")

    def test_query_whitelist_and_apply_guard_fail_before_runner(self):
        calls = []
        client = migration.Mysql(config(), lambda *args, **kwargs: calls.append(args))
        for sql in ("SELECT 1", "DELETE FROM edu_class_teacher_rel", migration.DDL):
            with self.subTest(statement=sql[:6]), self.assertRaises(migration.MigrationFailure):
                client.query(sql)
        self.assertEqual(calls, [])

    def test_runner_failures_are_redacted_not_retried_and_lost_ack_marks_ddl_uncertain(self):
        for failure in (OSError(PASSWORD), subprocess.TimeoutExpired(PASSWORD, 60, output=PRIVATE),
                        subprocess.CalledProcessError(1, PASSWORD, output=PRIVATE), UnicodeError(PRIVATE)):
            for sql in (migration.METADATA_SQL, migration.DDL):
                with self.subTest(kind=type(failure).__name__, ddl=sql == migration.DDL):
                    calls = []

                    def runner(*args, **kwargs):
                        calls.append(1)
                        raise failure

                    with self.assertRaises(migration.MigrationFailure) as caught:
                        migration.Mysql(config(apply=True), runner).query(sql)
                    self.assertEqual(len(calls), 1)
                    self.assertEqual(caught.exception.reason, "mysql_execution_failed")
                    self.assertEqual(caught.exception.ddl_may_be_applied, sql == migration.DDL)
                    self.assertNotIn(PASSWORD, str(caught.exception))
                    self.assertNotIn(PRIVATE, str(caught.exception))

    def test_command_failure_invalid_json_envelope_and_output_limit_are_redacted(self):
        for completed, expected in ((SimpleNamespace(returncode=1, stdout=PRIVATE, stderr=PASSWORD), "mysql_command_failed"),
                                    (SimpleNamespace(returncode=0, stdout=PRIVATE, stderr=PASSWORD), "invalid_mysql_result"),
                                    (SimpleNamespace(returncode=0, stdout='{}\n', stderr=""), "invalid_mysql_result"),
                                    (SimpleNamespace(returncode=0, stdout='[]\n', stderr=""), "invalid_mysql_result"),
                                    (SimpleNamespace(returncode=0, stdout=None, stderr=""), "mysql_output_limit")):
            with self.subTest(expected=expected), self.assertRaises(migration.MigrationFailure) as caught:
                migration.Mysql(config(), lambda *args, **kwargs: completed).query(migration.METADATA_SQL)
            self.assertEqual(caught.exception.reason, expected)
            self.assertNotIn(PASSWORD, str(caught.exception))
            self.assertNotIn(PRIVATE, str(caught.exception))
        with patch.object(migration, "MAX_STDOUT", 8), self.assertRaises(migration.MigrationFailure) as caught:
            migration.Mysql(config(), lambda *args, **kwargs: SimpleNamespace(returncode=0,
                stdout='["row",1,"' + "a" * 64 + '"]\n', stderr="")).query(migration.FINGERPRINT_SQL)
        self.assertEqual(caught.exception.reason, "mysql_output_limit")

    def test_nonempty_ddl_output_is_uncertain_and_never_treated_as_success(self):
        client = migration.Mysql(config(apply=True), lambda *args, **kwargs:
                                 SimpleNamespace(returncode=0, stdout='["unexpected"]\n', stderr=""))
        with self.assertRaises(migration.MigrationFailure) as caught:
            client.query(migration.DDL)
        self.assertEqual(caught.exception.reason, "unexpected_ddl_result")
        self.assertTrue(caught.exception.ddl_may_be_applied)


class MetadataAndFingerprintTest(unittest.TestCase):
    def test_approved_schema_and_fingerprint_contract_covers_every_original_field(self):
        original_columns = ("id", "tenant_id", "school_id", "class_id", "teacher_id", "subject_id",
                            "role_type", "main_flag", "start_date", "end_date", "status", "remark",
                            "creator", "create_time", "updater", "update_time", "deleted")
        self.assertEqual(migration.OLD_COLUMNS, original_columns)
        self.assertEqual(migration.NEW_COLUMNS, original_columns[:3] + ("semester_id",) + original_columns[3:])
        self.assertEqual(migration.OLD_INDEXES, {
            "PRIMARY": (False, ("id",)),
            "idx_teacher_id": (True, ("teacher_id",)),
            "uk_class_teacher_subject": (False, ("class_id", "teacher_id", "subject_id", "role_type")),
        })
        self.assertEqual(migration.NEW_INDEXES, {
            "PRIMARY": (False, ("id",)),
            "idx_teacher_id": (True, ("teacher_id",)),
            "uk_teacher_class_subject_term": (False, ("tenant_id", "school_id", "class_id", "teacher_id",
                "subject_id", "role_type", "semester_id", "deleted")),
        })
        for name in original_columns:
            self.assertIn("`" + name + "`", migration.FINGERPRINT_FIELDS)
        self.assertNotIn("semester_id", migration.FINGERPRINT_FIELDS)
        self.assertIn("CAST(`main_flag` AS UNSIGNED)", migration.FINGERPRINT_FIELDS)
        self.assertIn("CAST(`deleted` AS UNSIGNED)", migration.FINGERPRINT_FIELDS)
        self.assertEqual(migration.DDL.count("ALTER TABLE"), 1)
        self.assertEqual(migration.DDL.count("ADD COLUMN"), 1)
        self.assertEqual(migration.DDL.count("DROP INDEX"), 1)
        self.assertEqual(migration.DDL.count("ADD UNIQUE KEY"), 1)
        self.assertEqual(migration.DDL.count(";"), 1)
        self.assertIn("`semester_id` BIGINT NULL DEFAULT NULL", migration.DDL)

    def test_exact_original_and_new_states_are_accepted(self):
        for state in ("ORIGINAL", "NEW"):
            for version in ("8.0.0", "8.4.1-log", "9.6.0"):
                with self.subTest(state=state, version=version):
                    result = migration.classify_metadata(metadata(state, version=version))
                    self.assertEqual(result.state, state)
                    self.assertEqual(result.engine, "InnoDB")
                    self.assertEqual(result.version, version.removesuffix("-log"))

    def test_unknown_server_engine_or_non_base_table_is_rejected(self):
        for version in ("5.7.44", "10.6.0-MariaDB", "8.0.34-commercial", "9.6", "9.6.0;SELECT", None, 9):
            with self.subTest(version=version), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(metadata(version=version))
        for engine in ("MyISAM", "MEMORY", "innodb", None):
            with self.subTest(engine=engine), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(metadata(engine=engine))
        rows = metadata()
        rows[1][1] = "VIEW"
        with self.assertRaises(migration.MigrationFailure):
            migration.classify_metadata(rows)

    def test_missing_duplicate_or_unknown_metadata_records_fail_closed(self):
        original = metadata()
        for rows in (original[1:], [*original, original[0]], [*original, original[1]],
                     [*original, ["trigger", "unknown"]]):
            with self.subTest(records=len(rows)), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(rows)

    def test_unknown_columns_duplicate_names_ordinal_gaps_and_mixed_states_are_rejected(self):
        extra = metadata()
        extra.insert(2 + len(migration.OLD_COLUMNS), ["column", "unexpected", "bigint", "bigint", "YES", None, "", 18])
        duplicate = metadata()
        duplicate[3][1] = duplicate[2][1]
        ordinal = metadata()
        ordinal[3][7] = 100
        wrong_order = metadata()
        wrong_order[2][1], wrong_order[3][1] = wrong_order[3][1], wrong_order[2][1]
        old_columns_new_indexes = [row for row in metadata() if row[0] != "index"] + [row for row in metadata("NEW") if row[0] == "index"]
        new_columns_old_indexes = [row for row in metadata("NEW") if row[0] != "index"] + [row for row in metadata() if row[0] == "index"]
        for rows in (extra, duplicate, ordinal, wrong_order, old_columns_new_indexes, new_columns_old_indexes):
            with self.subTest(records=len(rows)), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(rows)

    def test_unknown_index_name_missing_index_or_changed_definition_is_rejected(self):
        extra = metadata()
        extra.append(["index", "unknown", 1, 1, "teacher_id", None, "BTREE", "A", "YES", None])
        missing = [row for row in metadata() if not (row[0] == "index" and row[1] == "idx_teacher_id")]
        wrong_unique = metadata()
        next(row for row in wrong_unique if row[:2] == ["index", "PRIMARY"])[2] = 1
        wrong_column = metadata()
        next(row for row in wrong_column if row[:2] == ["index", "idx_teacher_id"])[4] = "class_id"
        for rows in (extra, missing, wrong_unique, wrong_column):
            with self.subTest(records=len(rows)), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(rows)

    def test_prefix_expression_visibility_collation_index_type_and_sequence_are_strict(self):
        mutations = ((1, None), (2, True), (2, 2), (3, 0), (3, 2), (3, True), (4, None),
                     (5, 1), (6, "HASH"), (7, "D"), (8, "NO"), (9, "(`teacher_id` + 1)"))
        for position, value in mutations:
            rows = metadata()
            next(row for row in rows if row[:2] == ["index", "idx_teacher_id"])[position] = value
            with self.subTest(position=position, value=value), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(rows)
        rows = metadata()
        rows.append(copy.deepcopy(next(row for row in rows if row[:2] == ["index", "PRIMARY"])))
        with self.assertRaises(migration.MigrationFailure):
            migration.classify_metadata(rows)

    def test_new_semester_column_must_be_nullable_plain_signed_bigint_with_null_default(self):
        for position, value in ((2, "int"), (3, "bigint unsigned"), (4, "NO"), (5, "0"), (6, "VIRTUAL GENERATED")):
            rows = metadata("NEW")
            next(row for row in rows if row[:2] == ["column", "semester_id"])[position] = value
            with self.subTest(position=position, value=value), self.assertRaises(migration.MigrationFailure):
                migration.classify_metadata(rows)
        rows = metadata("NEW")
        next(row for row in rows if row[:2] == ["column", "semester_id"])[3] = "bigint(20)"
        self.assertEqual(migration.classify_metadata(rows).state, "NEW")

    def test_fingerprint_is_deterministic_and_contains_only_count_and_digest(self):
        expected = hashlib.sha256(("1:" + "1" * 64 + "\n2:" + "2" * 64 + "\n").encode()).hexdigest()
        self.assertEqual(migration.fingerprint(fingerprints()), {"rowCount": 2, "legacyFieldsSha256": expected})
        self.assertEqual(migration.fingerprint([["count", 0]]),
                         {"rowCount": 0, "legacyFieldsSha256": hashlib.sha256(b"").hexdigest()})

    def test_invalid_fingerprint_count_ids_digest_and_incomplete_rows_are_rejected(self):
        invalid = (
            [["count", -1]], [["count", migration.MAX_ROWS + 1]], [["count", True]],
            [["count", 0], ["count", 0]], [["count", 2], ["row", 1, "a" * 64]],
            [["count", 1], ["row", "1", "a" * 64]],
            [["count", 1], ["row", 1, "A" * 64]], [["count", 1], ["row", 1, "a" * 63]],
            [["count", 1], ["unknown", 1, "a" * 64]],
            [["count", 2], ["row", 1, "a" * 64], ["row", 1, "b" * 64]],
            [["count", 2], ["row", 2, "a" * 64], ["row", 1, "b" * 64]],
        )
        for rows in invalid:
            with self.subTest(rows=rows), self.assertRaises(migration.MigrationFailure):
                migration.fingerprint(rows)


class MigrationFlowTest(unittest.TestCase):
    def test_original_default_dry_run_has_no_ddl_or_business_dml(self):
        client = dry_client()
        report = migration.run_migration(config(), client)
        self.assertEqual(report["status"], "DRY_RUN")
        self.assertEqual(report["schemaState"], "ORIGINAL")
        self.assertFalse(report["ddlExecuted"])
        self.assertEqual(report["businessRowDml"], 0)
        self.assertEqual(report["automaticTermBackfills"], 0)
        self.assertTrue(report["requiresApplicationWritesPaused"])
        self.assertTrue(report["requiresSerializedInvocation"])
        self.assertEqual(client.calls, [migration.METADATA_SQL, migration.FINGERPRINT_SQL])
        self.assertEqual(client.steps, [])

    def test_existing_new_state_is_noop_even_when_apply_requested_and_has_nonnull_terms(self):
        for apply in (False, True):
            client = dry_client("NEW")
            report = migration.run_migration(config(apply=apply), client)
            self.assertEqual(report["status"], "NOOP")
            self.assertFalse(report["ddlExecuted"])
            self.assertEqual(report["before"], report["current"])
            self.assertFalse(report["historicalPreservationVerified"])
            self.assertEqual(report["verificationScope"], "CURRENT_SCHEMA_AND_ROWS_ONLY")
            self.assertNotIn("after", report)
            self.assertNotIn("legacyRowsPreserved", report)
            self.assertTrue(report["requiresSerializedInvocation"])
            self.assertNotIn(migration.NULL_COUNT_SQL, client.calls)
            self.assertNotIn(migration.DDL, client.calls)

    def test_apply_executes_exactly_one_atomic_alter_and_preserves_all_original_fields(self):
        client = apply_client()
        report = migration.run_migration(config(apply=True), client)
        self.assertEqual(report["status"], "APPLIED")
        self.assertEqual(report["schemaState"], "NEW")
        self.assertTrue(report["ddlExecuted"])
        self.assertTrue(report["legacyRowsPreserved"])
        self.assertEqual(report["nullTermRows"], 2)
        self.assertEqual(report["businessRowDml"], 0)
        self.assertEqual(report["automaticTermBackfills"], 0)
        self.assertEqual(report["before"], report["after"])
        self.assertEqual(client.calls.count(migration.DDL), 1)
        self.assertEqual(client.steps, [])
        self.assertNotIn("UPDATE ", migration.DDL)
        self.assertNotIn("INSERT ", migration.DDL)

    def test_empty_table_migrates_without_fabricated_backfill(self):
        report = migration.run_migration(config(apply=True), apply_client(before=[["count", 0]]))
        self.assertEqual(report["status"], "APPLIED")
        self.assertEqual(report["nullTermRows"], 0)
        self.assertEqual(report["before"], report["after"])

    def test_second_run_is_idempotent_noop_without_second_ddl(self):
        first = apply_client()
        second = dry_client("NEW")
        self.assertEqual(migration.run_migration(config(apply=True), first)["status"], "APPLIED")
        self.assertEqual(migration.run_migration(config(apply=True), second)["status"], "NOOP")
        self.assertEqual((first.calls + second.calls).count(migration.DDL), 1)

    def test_unknown_initial_state_blocks_before_fingerprints_or_ddl(self):
        rows = metadata()
        rows.append(["index", "custom_index", 1, 1, "status", None, "BTREE", "A", "YES", None])
        client = ScriptedMysql([(migration.METADATA_SQL, rows)])
        with self.assertRaises(migration.MigrationFailure) as caught:
            migration.run_migration(config(apply=True), client)
        self.assertFalse(caught.exception.ddl_may_be_applied)
        self.assertEqual(client.calls, [migration.METADATA_SQL])

    def test_metadata_change_before_alter_blocks_without_executing_ddl(self):
        for changed in (metadata("NEW"), metadata(version="9.6.1")):
            client = ScriptedMysql([(migration.METADATA_SQL, metadata()),
                                    (migration.FINGERPRINT_SQL, fingerprints()),
                                    (migration.METADATA_SQL, changed)])
            with self.assertRaises(migration.MigrationFailure) as caught:
                migration.run_migration(config(apply=True), client)
            self.assertEqual(caught.exception.reason, "preflight_metadata_changed")
            self.assertFalse(caught.exception.ddl_may_be_applied)
            self.assertNotIn(migration.DDL, client.calls)

    def test_ddl_lost_ack_is_never_retried_or_automatically_rolled_back(self):
        failure = migration.MigrationFailure("mysql_execution_failed", ddl_may_be_applied=True)
        client = apply_client(ddl_result=failure)
        with self.assertRaises(migration.MigrationFailure) as caught:
            migration.run_migration(config(apply=True), client)
        self.assertTrue(caught.exception.ddl_may_be_applied)
        self.assertEqual(caught.exception.preflight["before"], migration.fingerprint(fingerprints()))
        self.assertEqual(client.calls.count(migration.DDL), 1)
        self.assertEqual(client.calls[-1], migration.DDL)

    def test_original_field_attributes_or_version_change_after_alter_requires_manual_inspection(self):
        altered = metadata("NEW")
        next(row for row in altered if row[:2] == ["column", "remark"])[3] = "varchar(999)"
        for rows in (altered, metadata("NEW", version="9.6.1"), metadata()):
            client = apply_client(after_metadata=rows)
            with self.assertRaises(migration.MigrationFailure) as caught:
                migration.run_migration(config(apply=True), client)
            self.assertEqual(caught.exception.reason, "postflight_schema_mismatch")
            self.assertTrue(caught.exception.ddl_may_be_applied)
            self.assertEqual(client.calls.count(migration.DDL), 1)

    def test_changed_or_missing_original_rows_after_alter_are_not_reported_as_preserved(self):
        changed = fingerprints()
        changed[1][2] = "a" * 64
        for rows in (changed, fingerprints(1)):
            client = apply_client(after=rows)
            with self.assertRaises(migration.MigrationFailure) as caught:
                migration.run_migration(config(apply=True), client)
            self.assertEqual(caught.exception.reason, "legacy_row_fingerprint_changed")
            self.assertTrue(caught.exception.ddl_may_be_applied)
            self.assertNotIn(migration.NULL_COUNT_SQL, client.calls)

    def test_null_term_population_must_equal_all_legacy_rows_without_boolean_coercion(self):
        for null_rows in ([["null_terms", 0]], [["null_terms", 3]], [["null_terms", "2"]], [],
                          [["other", 2]], [["null_terms", 2], ["extra", 2]], [["null_terms", True]]):
            with self.subTest(shape=null_rows), self.assertRaises(migration.MigrationFailure) as caught:
                migration.run_migration(config(apply=True), apply_client(null_rows=null_rows))
            self.assertEqual(caught.exception.reason, "unexpected_term_population")
            self.assertTrue(caught.exception.ddl_may_be_applied)
        with self.assertRaises(migration.MigrationFailure):
            migration.run_migration(config(apply=True), apply_client(before=fingerprints(1),
                                                                     null_rows=[["null_terms", True]]))

    def test_failure_reports_are_redacted_and_uncertain_ddl_explicitly_requires_inspection(self):
        for failure in (migration.MigrationFailure("mysql_command_failed", ddl_may_be_applied=True),
                        RuntimeError(PASSWORD + PRIVATE + migration.DDL)):
            client = apply_client(ddl_result=failure)
            with contextlib.redirect_stdout(io.StringIO()) as output:
                result = migration.main({"MYSQL_PWD": PASSWORD, "EDU_APPLY_ASSIGNMENT_TERM_MIGRATION": "1"},
                                        ["--schema", SCHEMA], lambda value: client)
            self.assertEqual(result, 1)
            report = json.loads(output.getvalue())
            self.assertEqual(report["status"], "BLOCKED_OR_FAILED")
            self.assertTrue(report["manualInspectionRequired"])
            self.assertTrue(report["ddlMayBeApplied"])
            if isinstance(failure, migration.MigrationFailure):
                self.assertEqual(report["preflight"]["before"], migration.fingerprint(fingerprints()))
            self.assertNotIn(PASSWORD, output.getvalue())
            self.assertNotIn(PRIVATE, output.getvalue())
            self.assertNotIn("ALTER TABLE", output.getvalue())
            self.assertEqual(client.calls.count(migration.DDL), 1)

    def test_main_success_and_blocked_cli_print_only_structured_reports(self):
        with contextlib.redirect_stdout(io.StringIO()) as output:
            code = migration.main({"MYSQL_PWD": PASSWORD}, ["--schema", SCHEMA], lambda value: dry_client())
        self.assertEqual(code, 0)
        self.assertEqual(json.loads(output.getvalue())["status"], "DRY_RUN")
        self.assertNotIn(PASSWORD, output.getvalue())
        with contextlib.redirect_stdout(io.StringIO()) as output:
            code = migration.main({}, ["--schema", SCHEMA], lambda value: self.fail("client must not be created"))
        self.assertEqual(code, 1)
        self.assertEqual(json.loads(output.getvalue())["reason"], "mysql_password_environment_required")

    def test_production_acceptance_checks_do_not_use_optimization_removable_asserts(self):
        source = Path(migration.__file__).read_text(encoding="utf-8")
        self.assertFalse(any(isinstance(node, ast.Assert) for node in ast.walk(ast.parse(source))))


if __name__ == "__main__":
    unittest.main()
