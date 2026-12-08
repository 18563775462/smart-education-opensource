"""受限、无回填的任教学期列/索引增量迁移工具（MySQL InnoDB）。

默认只做只读 preflight/dry-run。仅支持固定127.0.0.1:3306及白名单schema：
  MYSQL_PWD=<私密环境值> python3 script/education_assignment_term_migration.py --schema edu_term_test_<hex>
真实DDL还需 EDU_APPLY_ASSIGNMENT_TERM_MIGRATION=1；MYSQL_USER默认root。
不得对运行旧版写入服务的业务库应用：新唯一键含nullable semester_id，旧写入可能写NULL重复。
操作者须事先暂停应用写入；工具检测前后行指纹变化，但不声称能阻止所有并发业务写入。
不读配置、不回填/修改业务行，不透传mysql stdout/stderr、SQL或异常原文，不自动重试/回滚DDL。
"""

import hashlib
import json
import os
import re
import subprocess
import sys
from dataclasses import dataclass, field
from typing import Any


TABLE = "edu_class_teacher_rel"
OLD_COLUMNS = (
    "id", "tenant_id", "school_id", "class_id", "teacher_id", "subject_id", "role_type",
    "main_flag", "start_date", "end_date", "status", "remark", "creator", "create_time",
    "updater", "update_time", "deleted",
)
NEW_COLUMNS = OLD_COLUMNS[:3] + ("semester_id",) + OLD_COLUMNS[3:]
OLD_INDEXES = {
    "PRIMARY": (False, ("id",)),
    "idx_teacher_id": (True, ("teacher_id",)),
    "uk_class_teacher_subject": (False, ("class_id", "teacher_id", "subject_id", "role_type")),
}
NEW_INDEXES = {
    "PRIMARY": OLD_INDEXES["PRIMARY"],
    "idx_teacher_id": OLD_INDEXES["idx_teacher_id"],
    "uk_teacher_class_subject_term": (False, (
        "tenant_id", "school_id", "class_id", "teacher_id", "subject_id", "role_type", "semester_id", "deleted")),
}
MAX_ROWS = 500_000
TIMEOUT = 60
MAX_STDOUT = 64 * 1024 * 1024
DDL = """ALTER TABLE `edu_class_teacher_rel`
  ADD COLUMN `semester_id` BIGINT NULL DEFAULT NULL COMMENT '明确核验的任教学期；NULL为历史未核验' AFTER `school_id`,
  DROP INDEX `uk_class_teacher_subject`,
  ADD UNIQUE KEY `uk_teacher_class_subject_term`
    (`tenant_id`,`school_id`,`class_id`,`teacher_id`,`subject_id`,`role_type`,`semester_id`,`deleted`);"""

METADATA_SQL = """SELECT JSON_ARRAY('server', VERSION());
SELECT JSON_ARRAY('table', TABLE_TYPE, ENGINE)
  FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='edu_class_teacher_rel';
SELECT JSON_ARRAY('column', COLUMN_NAME, DATA_TYPE, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA, ORDINAL_POSITION)
  FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='edu_class_teacher_rel'
  ORDER BY ORDINAL_POSITION;
SELECT JSON_ARRAY('index', INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME, SUB_PART, INDEX_TYPE, COLLATION, IS_VISIBLE, EXPRESSION)
  FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='edu_class_teacher_rel'
  ORDER BY INDEX_NAME, SEQ_IN_INDEX;"""

# Server-side per-row digests contain every original field, with NULL/type boundaries preserved by JSON_ARRAY.
# BIT values are normalized explicitly. No original field value is returned to Python/stdout.
FINGERPRINT_FIELDS = ",".join(
    f"CAST(`{name}` AS UNSIGNED)" if name in {"main_flag", "deleted"} else f"`{name}`"
    for name in OLD_COLUMNS
)
FINGERPRINT_SQL = f"""SELECT JSON_ARRAY('count', COUNT(*)) FROM `edu_class_teacher_rel`;
SELECT JSON_ARRAY('row', `id`, SHA2(CAST(JSON_ARRAY({FINGERPRINT_FIELDS}) AS CHAR CHARACTER SET utf8mb4),256))
  FROM `edu_class_teacher_rel` ORDER BY `id` LIMIT {MAX_ROWS + 1};"""
NULL_COUNT_SQL = "SELECT JSON_ARRAY('null_terms', COUNT(*)) FROM `edu_class_teacher_rel` WHERE `semester_id` IS NULL;"


class MigrationFailure(Exception):
    def __init__(self, reason: str, *, ddl_may_be_applied=False):
        super().__init__(reason)
        self.reason = reason
        self.ddl_may_be_applied = ddl_may_be_applied
        self.preflight = None


@dataclass(repr=False)
class Config:
    schema: str
    user: str
    password: str = field(repr=False)
    apply: bool = False


def validate_schema(value: str) -> str:
    if (not isinstance(value, str) or len(value) > 64
            or (value != "ruoyi-vue-pro" and re.fullmatch(r"edu_term_test_[a-f0-9]+", value) is None)):
        raise MigrationFailure("schema_not_allowlisted")
    return value


def config_from_env(environment, argv=()) -> Config:
    if len(argv) not in {0, 2} or (argv and argv[0] != "--schema"):
        raise MigrationFailure("invalid_arguments")
    schema = validate_schema(argv[1] if argv else "ruoyi-vue-pro")
    password = environment.get("MYSQL_PWD", "")
    if not isinstance(password, str) or not password:
        raise MigrationFailure("mysql_password_environment_required")
    user = environment.get("MYSQL_USER", "root")
    if not isinstance(user, str) or re.fullmatch(r"[A-Za-z0-9_.@-]{1,64}", user) is None:
        raise MigrationFailure("invalid_mysql_user")
    return Config(schema, user, password,
                  environment.get("EDU_APPLY_ASSIGNMENT_TERM_MIGRATION") == "1")


class Mysql:
    def __init__(self, config: Config, runner=None):
        self.config = config
        self.runner = subprocess.run if runner is None else runner

    def command(self) -> list[str]:
        validate_schema(self.config.schema)
        return ["mysql", "--no-defaults", "--no-login-paths", "--protocol=tcp",
                "--host=127.0.0.1", "--port=3306", "--user=" + self.config.user,
                "--database=" + self.config.schema, "--batch", "--raw", "--skip-column-names",
                "--default-character-set=utf8mb4", "--connect-timeout=5", "--skip-reconnect", "--local-infile=0"]

    def query(self, sql: str) -> list[list[Any]]:
        if sql not in {METADATA_SQL, FINGERPRINT_SQL, NULL_COUNT_SQL, DDL}:
            raise MigrationFailure("unapproved_statement")
        if sql == DDL and not self.config.apply:
            raise MigrationFailure("apply_flag_required")
        environment = dict(os.environ)
        for name in ("MYSQL_HOST", "MYSQL_TCP_PORT", "MYSQL_UNIX_PORT", "MYSQL_TEST_LOGIN_FILE", "MYSQL_HOME"):
            environment.pop(name, None)
        environment["MYSQL_PWD"] = self.config.password
        try:
            # SET is connection-local, not a business write; TIMESTAMP fingerprints use UTC in every connection.
            completed = self.runner(self.command(), input="SET SESSION time_zone='+00:00';\n" + sql,
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, encoding="utf-8",
                timeout=TIMEOUT, check=False, env=environment)
        except (OSError, subprocess.SubprocessError, UnicodeError):
            raise MigrationFailure("mysql_execution_failed", ddl_may_be_applied=sql == DDL) from None
        if completed.returncode != 0:
            raise MigrationFailure("mysql_command_failed", ddl_may_be_applied=sql == DDL)
        if not isinstance(completed.stdout, str) or len(completed.stdout.encode("utf-8")) > MAX_STDOUT:
            raise MigrationFailure("mysql_output_limit", ddl_may_be_applied=sql == DDL)
        try:
            result = [json.loads(line) for line in completed.stdout.splitlines() if line]
        except (ValueError, TypeError):
            raise MigrationFailure("invalid_mysql_result", ddl_may_be_applied=sql == DDL) from None
        if not all(isinstance(row, list) and row for row in result):
            raise MigrationFailure("invalid_mysql_result", ddl_may_be_applied=sql == DDL)
        if sql == DDL and result:
            raise MigrationFailure("unexpected_ddl_result", ddl_may_be_applied=True)
        return result


@dataclass(repr=False)
class Metadata:
    state: str
    engine: str
    version: str
    columns: dict[str, tuple]


def classify_metadata(rows: list[list[Any]]) -> Metadata:
    server = [row for row in rows if row[0] == "server"]
    tables = [row for row in rows if row[0] == "table"]
    columns = [row for row in rows if row[0] == "column"]
    indexes = [row for row in rows if row[0] == "index"]
    if len(server) != 1 or len(server[0]) != 2 or len(tables) != 1 or len(tables[0]) != 3:
        raise MigrationFailure("unsupported_table_metadata")
    version = server[0][1]
    if not isinstance(version, str) or re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-log)?", version) is None:
        raise MigrationFailure("unsupported_mysql_version")
    numeric_version = version.removesuffix("-log")
    if tuple(int(part) for part in numeric_version.split(".")) < (8, 0, 0):
        raise MigrationFailure("unsupported_mysql_version")
    if tables[0][1:] != ["BASE TABLE", "InnoDB"]:
        raise MigrationFailure("innodb_base_table_required")
    if any(row[0] not in {"server", "table", "column", "index"} for row in rows):
        raise MigrationFailure("unknown_metadata_record")
    if (not columns or any(len(row) != 8 for row in columns)
            or [row[7] for row in columns] != list(range(1, len(columns) + 1))):
        raise MigrationFailure("unknown_column_state")
    names = tuple(row[1] for row in columns)
    if len(set(names)) != len(names):
        raise MigrationFailure("unknown_column_state")
    # Old column types/defaults are captured, then must remain byte-for-byte identical after ALTER.
    attributes = {row[1]: tuple(row[2:7]) for row in columns}
    return _classify_indexes(names, attributes, indexes, numeric_version)


def _classify_indexes(names, attributes, indexes, version) -> Metadata:
    actual = {}
    for row in indexes:
        if (len(row) != 10 or not isinstance(row[1], str) or type(row[2]) is not int
                or row[2] not in {0, 1} or type(row[3]) is not int or not isinstance(row[4], str)
                or row[5] is not None or row[6:] != ["BTREE", "A", "YES", None]):
            raise MigrationFailure("unknown_index_state")
        definition = actual.setdefault(row[1], [bool(row[2]), []])
        if definition[0] != bool(row[2]) or row[3] != len(definition[1]) + 1:
            raise MigrationFailure("unknown_index_state")
        definition[1].append(row[4])
    actual = {name: (value[0], tuple(value[1])) for name, value in actual.items()}
    if names == OLD_COLUMNS and actual == OLD_INDEXES:
        return Metadata("ORIGINAL", "InnoDB", version, attributes)
    if names == NEW_COLUMNS and actual == NEW_INDEXES:
        field = attributes["semester_id"]
        if (field[0] != "bigint" or field[1].lower() not in {"bigint", "bigint(20)"}
                or field[2:] != ("YES", None, "")):
            raise MigrationFailure("unknown_semester_column_definition")
        return Metadata("NEW", "InnoDB", version, attributes)
    raise MigrationFailure("unknown_column_or_index_state")


def fingerprint(rows: list[list[Any]]) -> dict[str, Any]:
    counts = [row for row in rows if row[0] == "count"]
    if len(counts) != 1 or len(counts[0]) != 2 or type(counts[0][1]) is not int:
        raise MigrationFailure("invalid_row_fingerprint")
    count = counts[0][1]
    if not 0 <= count <= MAX_ROWS:
        raise MigrationFailure("row_limit_exceeded")
    digest = hashlib.sha256()
    previous = None
    seen = 0
    for row in rows:
        if row[0] == "count":
            continue
        if (len(row) != 3 or row[0] != "row" or type(row[1]) is not int
                or not isinstance(row[2], str) or re.fullmatch(r"[a-f0-9]{64}", row[2]) is None
                or previous is not None and row[1] <= previous):
            raise MigrationFailure("invalid_row_fingerprint")
        previous = row[1]
        digest.update(str(row[1]).encode("ascii") + b":" + row[2].encode("ascii") + b"\n")
        seen += 1
    if seen != count:
        raise MigrationFailure("row_count_changed_or_incomplete")
    return {"rowCount": count, "legacyFieldsSha256": digest.hexdigest()}


def run_migration(config: Config, mysql=None) -> dict[str, Any]:
    validate_schema(config.schema)
    client = Mysql(config) if mysql is None else mysql
    before_metadata = classify_metadata(client.query(METADATA_SQL))
    before = fingerprint(client.query(FINGERPRINT_SQL))
    report = {"schema": config.schema, "table": TABLE, "engine": before_metadata.engine,
              "serverVersion": before_metadata.version, "schemaState": before_metadata.state,
              "applyRequested": config.apply, "businessRowDml": 0, "automaticTermBackfills": 0,
              "before": before, "requiresApplicationWritesPaused": True,
              "requiresSerializedInvocation": True,
              "warning": "NULL_TERM_UNIQUENESS_REQUIRES_NEW_WRITERS"}
    if before_metadata.state == "NEW":
        report.update(status="NOOP", ddlExecuted=False, current=before,
                      historicalPreservationVerified=False,
                      verificationScope="CURRENT_SCHEMA_AND_ROWS_ONLY")
        return report
    if not config.apply:
        report.update(status="DRY_RUN", ddlExecuted=False)
        return report
    attempted = False
    try:
        # Recheck metadata immediately before the one approved statement; no blind DROP/retry.
        if classify_metadata(client.query(METADATA_SQL)) != before_metadata:
            raise MigrationFailure("preflight_metadata_changed")
        attempted = True
        client.query(DDL)
        after_metadata = classify_metadata(client.query(METADATA_SQL))
        after = fingerprint(client.query(FINGERPRINT_SQL))
        old_attributes = {name: after_metadata.columns[name] for name in OLD_COLUMNS}
        if (after_metadata.state != "NEW" or after_metadata.version != before_metadata.version
                or old_attributes != before_metadata.columns):
            raise MigrationFailure("postflight_schema_mismatch")
        if before != after:
            raise MigrationFailure("legacy_row_fingerprint_changed")
        null_rows = client.query(NULL_COUNT_SQL)
        if (len(null_rows) != 1 or len(null_rows[0]) != 2 or null_rows[0][0] != "null_terms"
                or type(null_rows[0][1]) is not int or null_rows[0][1] != before["rowCount"]):
            raise MigrationFailure("unexpected_term_population")
        report.update(status="APPLIED", schemaState="NEW", ddlExecuted=True,
                      after=after, legacyRowsPreserved=True, nullTermRows=before["rowCount"])
        return report
    except MigrationFailure as error:
        # Retain non-sensitive pre-DDL evidence even when the server acknowledgement is lost.
        error.preflight = report
        if attempted:
            error.ddl_may_be_applied = True
        raise


def main(environment=None, argv=None, mysql_factory=Mysql) -> int:
    environment = os.environ if environment is None else environment
    argv = sys.argv[1:] if argv is None else argv
    try:
        config = config_from_env(environment, argv)
        report = run_migration(config, mysql_factory(config))
    except MigrationFailure as error:
        report = {"status": "BLOCKED_OR_FAILED", "reason": error.reason,
                  "ddlMayBeApplied": error.ddl_may_be_applied,
                  "manualInspectionRequired": error.ddl_may_be_applied}
        if error.preflight is not None:
            report["preflight"] = error.preflight
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 1
    except Exception:
        print(json.dumps({"status": "BLOCKED_OR_FAILED", "reason": "unexpected_error_redacted",
                          "ddlMayBeApplied": True, "manualInspectionRequired": True}, ensure_ascii=False, indent=2))
        return 1
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
