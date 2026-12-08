"""Retained synthetic MySQL migration acceptance; never connects to the business schema.

Requires EDU_CREATE_RETAINED_TERM_TEST_SCHEMA=1 and MYSQL_PWD. Creates two fresh
edu_term_test_<uuid> schemas and retains all rows/indexes. No DROP/DELETE, no model
calls, no credential/config file reads. stdout is a redacted JSON report only.
"""

import json
import os
import subprocess
import sys
import uuid

import education_assignment_term_migration as migration


ORIGINAL_DDL = """CREATE TABLE `edu_class_teacher_rel` (
 id BIGINT NOT NULL, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
 class_id BIGINT NOT NULL, teacher_id BIGINT NOT NULL, subject_id BIGINT NOT NULL,
 role_type INT NOT NULL, main_flag BIT(1) NOT NULL DEFAULT b'0',
 start_date DATE NULL, end_date DATE NULL, status INT NOT NULL DEFAULT 0,
 remark VARCHAR(1000) NULL, creator VARCHAR(64) NULL, create_time DATETIME NULL,
 updater VARCHAR(64) NULL, update_time DATETIME NULL, deleted BIT(1) NOT NULL DEFAULT b'0',
 PRIMARY KEY(id), KEY idx_teacher_id(teacher_id),
 UNIQUE KEY uk_class_teacher_subject(class_id,teacher_id,subject_id,role_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;"""
SEED = """INSERT INTO edu_class_teacher_rel
 (id,tenant_id,school_id,class_id,teacher_id,subject_id,role_type,start_date,end_date,status,remark)
 VALUES (1,1,7,30,70,60,1,'2026-08-30','2027-08-29',0,'合成数据; DROP TABLE is text only'),
 (2,1,7,31,70,60,1,NULL,NULL,1,'合成未绑定记录');"""
BOUND = """INSERT INTO edu_class_teacher_rel
 (id,tenant_id,school_id,class_id,teacher_id,subject_id,role_type,semester_id,status)
 VALUES (3,1,7,30,70,60,1,101,0),(4,1,7,30,70,60,1,102,0);"""
DUPLICATE = """INSERT INTO edu_class_teacher_rel
 (id,tenant_id,school_id,class_id,teacher_id,subject_id,role_type,semester_id,status)
 VALUES (5,1,7,30,70,60,1,101,0);"""


class Failure(Exception):
    pass


def check(passed, name, condition):
    if not condition:
        raise Failure(name)
    passed.append(name)


def execute(config, sql, *, create=False, duplicate=False):
    migration.validate_schema(config.schema)
    if not config.schema.startswith('edu_term_test_'):
        raise Failure('synthetic_schema_required')
    command = migration.Mysql(config).command()
    if create:
        command = [item if not item.startswith('--database=') else '--database=information_schema'
                   for item in command]
    environment = dict(os.environ)
    for key in ('MYSQL_HOST', 'MYSQL_TCP_PORT', 'MYSQL_UNIX_PORT', 'MYSQL_TEST_LOGIN_FILE', 'MYSQL_HOME'):
        environment.pop(key, None)
    environment['MYSQL_PWD'] = config.password
    try:
        result = subprocess.run(command, input=sql, text=True, encoding='utf-8',
                                capture_output=True, env=environment, timeout=60, check=False)
    except (OSError, subprocess.SubprocessError, UnicodeError):
        raise Failure('synthetic_mysql_execution_failed') from None
    if duplicate:
        if result.returncode == 0 or 'ERROR 1062 (' not in result.stderr:
            raise Failure('expected_mysql_duplicate_rejection')
        return []
    if result.returncode:
        raise Failure('synthetic_mysql_statement_failed')
    try:
        return [json.loads(line) for line in result.stdout.splitlines() if line]
    except ValueError:
        raise Failure('synthetic_mysql_result_invalid') from None


def fresh_config(environment, retained):
    schema = 'edu_term_test_' + uuid.uuid4().hex
    config = migration.config_from_env(environment, ['--schema', schema])
    config.apply = True
    retained.append(schema)
    # No IF NOT EXISTS: never take ownership of an existing schema on a collision.
    execute(config, f'CREATE DATABASE `{schema}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;', create=True)
    return config


def run(environment, retained=None):
    if environment.get('EDU_CREATE_RETAINED_TERM_TEST_SCHEMA') != '1':
        raise Failure('retained_synthetic_creation_consent_required')
    passed = []
    retained = [] if retained is None else retained
    config = fresh_config(environment, retained)
    execute(config, ORIGINAL_DDL + SEED)
    reader = migration.Config(config.schema, config.user, config.password, apply=False)
    dry = migration.run_migration(reader)
    check(passed, 'original_preflight_dry_run', dry['status'] == 'DRY_RUN' and dry['ddlExecuted'] is False)
    check(passed, 'dry_run_two_rows_retained', dry['before']['rowCount'] == 2)
    metadata = migration.classify_metadata(migration.Mysql(reader).query(migration.METADATA_SQL))
    check(passed, 'dry_run_did_not_alter_schema', metadata.state == 'ORIGINAL')
    applied = migration.run_migration(config)
    check(passed, 'atomic_alter_applied', applied['status'] == 'APPLIED' and applied['schemaState'] == 'NEW')
    check(passed, 'legacy_fields_exact_digest_retained', applied['before'] == applied['after'] == dry['before'])
    check(passed, 'no_legacy_term_guesses', applied['nullTermRows'] == 2 and applied['automaticTermBackfills'] == 0)
    again = migration.run_migration(config)
    check(passed, 'repeated_apply_noop', again['status'] == 'NOOP' and again['ddlExecuted'] is False)
    check(passed, 'noop_digest_unchanged', again['current'] == applied['after']
          and again['historicalPreservationVerified'] is False)
    execute(config, BOUND)
    rows = execute(config, "SELECT JSON_ARRAY(COUNT(*),COUNT(DISTINCT semester_id)) FROM edu_class_teacher_rel WHERE id IN(3,4);")
    check(passed, 'same_tuple_two_terms_coexist', rows == [[2, 2]])
    execute(config, DUPLICATE, duplicate=True)
    rows = execute(config, "SELECT JSON_ARRAY(COUNT(*),SUM(semester_id IS NULL),SUM(id=5)) FROM edu_class_teacher_rel;")
    check(passed, 'duplicate_same_term_rejected_without_extra_row', rows == [[4, 2, 0]])
    state = migration.classify_metadata(migration.Mysql(config).query(migration.METADATA_SQL))
    check(passed, 'new_definition_still_exact', state.state == 'NEW')

    unknown = fresh_config(environment, retained)
    execute(unknown, ORIGINAL_DDL + SEED + 'CREATE INDEX unexpected_index ON edu_class_teacher_rel(school_id);')
    before = migration.fingerprint(migration.Mysql(unknown).query(migration.FINGERPRINT_SQL))
    try:
        migration.run_migration(unknown)
        raise Failure('unknown_definition_was_not_rejected')
    except migration.MigrationFailure as error:
        check(passed, 'unknown_index_refused_before_ddl', error.reason == 'unknown_column_or_index_state'
              and error.ddl_may_be_applied is False)
    check(passed, 'unknown_schema_rows_unchanged', before == migration.fingerprint(
        migration.Mysql(unknown).query(migration.FINGERPRINT_SQL)))
    rows = execute(unknown, "SELECT JSON_ARRAY(COUNT(*)) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='edu_class_teacher_rel' AND COLUMN_NAME='semester_id';")
    check(passed, 'unknown_schema_no_new_column', rows == [[0]])
    return {
        'status': 'PASSED', 'passedCount': len(passed), 'passed': passed,
        'mysqlVersion': applied['serverVersion'], 'engine': applied['engine'],
        'retainedSchemas': [config.schema, unknown.schema], 'initialRowsFingerprint': applied['before'],
        'retainedPrimaryRows': 4, 'businessSchemaAccessed': False, 'deletedRecords': 0,
        'modelCalls': 0, 'scope': 'SYNTHETIC_MYSQL_MIGRATION_ONLY',
        'limitations': ['NOT_BUSINESS_MIGRATION', 'NOT_HTTP_AUTHORIZATION', 'NOT_TERM_ACL_ACCEPTANCE'],
    }


def main(environment=None):
    retained = []
    try:
        report = run(os.environ if environment is None else environment, retained)
    except (Failure, migration.MigrationFailure) as error:
        # Exceptions carry fixed identifiers; never emit subprocess stderr/SQL/credentials.
        print(json.dumps({'status': 'FAILED', 'reason': str(error), 'testSchemasRetained': True,
                          'createdOrAttemptedSchemas': retained}))
        return 1
    except Exception:
        print(json.dumps({'status': 'FAILED', 'reason': 'unexpected_error_redacted', 'testSchemasRetained': True,
                          'createdOrAttemptedSchemas': retained}))
        return 1
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == '__main__':
    sys.exit(main())
