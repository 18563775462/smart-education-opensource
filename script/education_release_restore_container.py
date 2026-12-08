"""Restore a retained encrypted backup into a NEW isolated local Docker MySQL.

Never connects to the original MySQL, publishes ports, pulls images, deletes
resources or switches the application database. All newly created resources
and restored data are retained, including on failure. This is an independent
MySQL instance on the SAME host, not off-site/cross-region recovery.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import sys
import time
from urllib.parse import urlsplit
import uuid

import education_release_backup as backup


IMAGE_PATTERN = re.compile(r"sha256:[0-9a-f]{64}\Z")
RESOURCE_PATTERN = re.compile(r"edu-restore-[0-9a-f]{32}-(mysql|init|data|secrets)\Z")
LABEL = "education.restore-drill"
SOCKET = "/var/run/mysqld/mysqld.sock"
DEFAULTS_FILE = "/drill-secrets/client.cnf"
SAFE_SQL_MODE = "--init-command=" + backup.IMPORT_SQL_INIT


def resource_name(value):
    if not isinstance(value, str) or not RESOURCE_PATTERN.fullmatch(value):
        raise backup.BackupError("UNSAFE_DOCKER_RESOURCE_NAME")
    return value


def read_source_manifest(private, artifact_name, source_report_name):
    """Authenticate before the caller makes ANY Docker call. Report is not signed."""
    private._leaf(artifact_name)
    private._leaf(source_report_name)
    if not artifact_name.endswith(".edubak") or not source_report_name.endswith(".json"):
        raise backup.BackupError("INVALID_SOURCE_ARTIFACT_NAME")
    envelope = private.read(artifact_name, backup.MAX_ENVELOPE_BYTES)
    key = private.read(backup.KEY_NAME, 32)  # Unlike key(), never generate a missing key.
    plaintext, header = backup.decrypt_backup(envelope, key)
    try:
        source = json.loads(private.read(source_report_name, 256 * 1024))
        mode = source["lowerCaseTableNames"]
        expected = source["sourceBefore"]
        fields = {"tableCount", "rowCount", "fingerprintSha256", "defaultCharset", "defaultCollation"}
        if (not isinstance(source, dict) or type(source.get("formatVersion")) is not int or source.get("formatVersion") != 1
                or source.get("status") != "PASSED" or source.get("sourceDatabase") != backup.SOURCE_DATABASE
                or type(mode) is not int or mode not in {0, 1, 2}
                or not isinstance(expected, dict) or set(expected) != fields
                or type(expected["tableCount"]) is not int or expected["tableCount"] <= 0
                or type(expected["rowCount"]) is not int or expected["rowCount"] < 0
                or not isinstance(expected["fingerprintSha256"], str)
                or not backup.HASH_PATTERN.fullmatch(expected["fingerprintSha256"])
                or source.get("sourceAfter") != expected or source.get("restored") != expected
                or source.get("startedAt") != header["createdAt"]
                or source.get("encryptedBytes") != len(envelope)
                or source.get("encryptedSha256") != hashlib.sha256(envelope).hexdigest()
                or source.get("plaintextBytes") != len(plaintext)
                or source.get("plaintextSha256") != header["plainSha256"]
                or expected["defaultCharset"] != header["defaultCharset"]
                or expected["defaultCollation"] != header["defaultCollation"]):
            raise ValueError()
        # Mac LCTN=2 and Linux LCTN=1 share case-insensitive ASCII table identity.
        # Case-sensitive backups require a case-sensitive destination instead.
        destination_mode = 0 if mode == 0 else 1
        tables = backup.validate_dump(plaintext, case_mode=destination_mode)
        if len(tables) != expected["tableCount"]:
            raise backup.BackupError("SOURCE_REPORT_TABLE_MANIFEST_MISMATCH")
        return plaintext, header, dict(expected), mode, destination_mode, tables
    except (ValueError, TypeError, KeyError, UnicodeError):
        raise backup.BackupError("SOURCE_REPORT_ARTIFACT_BINDING_INVALID") from None


class DockerDriver:
    """Local Unix-socket Docker only; no shell subprocess or password arguments."""
    def __init__(self, runner=None):
        self.runner = runner or backup.ProcessRunner()
        self.prefix = None
        self.verified_child_id = None

    def _run(self, arguments, *, data=None, maximum=2 * 1024 * 1024, timeout=300):
        try:
            return self.runner.run(arguments, input_data=data, maximum=maximum, timeout=timeout)
        except backup.BackupError as error:
            code = "DOCKER_COMMAND_TIMEOUT" if error.code == "MYSQL_COMMAND_TIMEOUT" else "DOCKER_COMMAND_FAILED"
            raise backup.BackupError(code) from None

    def connect(self):
        executable = next((str(path) for path in map(Path, ("/opt/homebrew/bin/docker", "/usr/local/bin/docker", "/usr/bin/docker"))
                           if path.is_file() and os.access(path, os.X_OK)), None)
        if not executable:
            raise backup.BackupError("DOCKER_CLI_UNAVAILABLE")
        try:
            contexts = json.loads(self._run([executable, "context", "inspect"], maximum=128 * 1024))
            endpoint = contexts[0]["Endpoints"]["docker"]["Host"]
            url = urlsplit(endpoint)
            if (len(contexts) != 1 or url.scheme != "unix" or url.netloc or url.query or url.fragment
                    or not Path(url.path).is_absolute() or "\x00" in endpoint
                    or not stat.S_ISSOCK(Path(url.path).stat().st_mode)):
                raise ValueError()
            self.prefix = [executable, "--host=" + endpoint]
        except (ValueError, KeyError, TypeError, IndexError, OSError):
            raise backup.BackupError("DOCKER_LOCAL_UNIX_SOCKET_REQUIRED") from None

    def call(self, *arguments, data=None, maximum=2 * 1024 * 1024, timeout=300):
        if self.prefix is None:
            raise backup.BackupError("DOCKER_NOT_CONNECTED")
        return self._run([*self.prefix, *arguments], data=data, maximum=maximum, timeout=timeout)

    def verify_image(self, image_id):
        if not isinstance(image_id, str) or not IMAGE_PATTERN.fullmatch(image_id):
            raise backup.BackupError("IMMUTABLE_MYSQL_IMAGE_ID_REQUIRED")
        self.connect()
        try:
            # Docker's containerd store may expose an immutable index ID, with a
            # different platform-selected child ID that cannot be run by itself.
            roots = json.loads(self.call("image", "inspect", image_id))
            root = roots[0]
            if (len(roots) != 1 or root["Id"] != image_id
                    or "mysql:9.6.0" not in root.get("RepoTags", [])):
                raise ValueError()
            children = json.loads(self.call("image", "inspect", "--platform", "linux/amd64", image_id))
            child = children[0]
            if (len(children) != 1 or child["Os"] != "linux" or child["Architecture"] != "amd64"
                    or not isinstance(child.get("Id"), str) or not IMAGE_PATTERN.fullmatch(child["Id"])):
                raise ValueError()
            self.verified_child_id = child["Id"]
        except (ValueError, KeyError, TypeError, IndexError):
            raise backup.BackupError("MYSQL_IMAGE_IDENTITY_MISMATCH") from None
        return image_id

    def require_absent(self, resources):
        containers = set(self.call("container", "ls", "--all", "--format", "{{.Names}}").decode().splitlines())
        volumes = set(self.call("volume", "ls", "--format", "{{.Name}}").decode().splitlines())
        for role, name in resources.items():
            resource_name(name)
            if name in (containers if role in {"container", "initializer"} else volumes):
                raise backup.BackupError("DOCKER_RESOURCE_ALREADY_EXISTS")

    def create_volume(self, name, marker, role):
        resource_name(name)
        self.call("volume", "create", "--label", LABEL + "=" + marker,
                  "--label", "education.restore-role=" + role, name)
        try:
            value = json.loads(self.call("volume", "inspect", name))[0]
            if value["Name"] != name or value.get("Labels", {}).get(LABEL) != marker:
                raise ValueError()
        except (ValueError, KeyError, TypeError, IndexError):
            raise backup.BackupError("DOCKER_VOLUME_OWNERSHIP_MISMATCH") from None

    def initialize_secret(self, resources, image_id, marker):
        # Only generated hex travels on stdin. The constant shell program is
        # inside a fresh isolated container; secrets never enter its argv/layers.
        program = (
            'set -eu; set -C; umask 077; IFS= read -r password; '
            'printf "%s\\n" "$password" > /drill-secrets/root-password; '
            'printf "[client]\\nuser=root\\npassword=%s\\n" "$password" > /drill-secrets/client.cnf; '
            'chown mysql:mysql /drill-secrets/root-password /drill-secrets/client.cnf; '
            'chmod 600 /drill-secrets/root-password /drill-secrets/client.cnf; unset password'
        )
        self.call("run", "--interactive", "--pull=never", "--name", resources["initializer"], "--label", LABEL + "=" + marker,
                  "--network", "none", "--read-only", "--user", "0:0", "--memory", "128m", "--cpus", "1",
                  "--platform", "linux/amd64",
                  "--mount", "type=volume,source=" + resources["secrets"] + ",target=/drill-secrets",
                  "--entrypoint", "/bin/sh", image_id, "-c", program,
                  data=os.urandom(32).hex().encode() + b"\n", timeout=120)

    def start_mysql(self, resources, image_id, marker, mode, header):
        defaults = backup.SchemaDefaults(header["defaultCharset"], header["defaultCollation"])
        self.call("run", "--detach", "--pull=never", "--name", resources["container"],
                  "--label", LABEL + "=" + marker, "--network", "none", "--read-only",
                  "--platform", "linux/amd64",
                  "--security-opt", "no-new-privileges:true", "--memory", "1024m", "--cpus", "1",
                  "--memory-swap", "1024m",
                  "--pids-limit", "256", "--tmpfs", "/tmp:size=64m,mode=1777",
                  "--tmpfs", "/var/run/mysqld:size=16m,mode=1777",
                  "--mount", "type=volume,source=" + resources["data"] + ",target=/var/lib/mysql",
                  "--mount", "type=volume,source=" + resources["secrets"] + ",target=/drill-secrets,readonly",
                  "--env", "MYSQL_ROOT_PASSWORD_FILE=/drill-secrets/root-password", image_id,
                  "--lower-case-table-names=" + str(mode), "--character-set-server=" + defaults.character_set,
                  "--collation-server=" + defaults.collation, "--secure-file-priv=NULL", "--skip-log-bin",
                  "--max-allowed-packet=268435456", timeout=120)

    def mysql(self, container, data, *, schema=None):
        resource_name(container)
        if schema is not None:
            backup._safe_schema(schema)
        arguments = ["exec", "--interactive", container, "mysql", "--defaults-file=" + DEFAULTS_FILE,
                     "--no-login-paths", "--protocol=SOCKET", "--socket=" + SOCKET, "--user=root",
                     "--default-character-set=utf8mb4", SAFE_SQL_MODE, "--batch", "--raw",
                     "--skip-reconnect",
                     "--skip-column-names", "--silent", "--binary-mode=1", "--local-infile=0",
                     "--max-allowed-packet=268435456"]
        if schema is not None:
            arguments.append("--database=" + schema)
        return self.call(*arguments, data=data)

    def wait_ready(self, container, *, timeout=360):
        deadline = time.monotonic() + timeout
        while True:
            state = json.loads(self.call("inspect", "--format", "{{json .State}}", container))
            if not state.get("Running"):
                raise backup.BackupError("MYSQL_CONTAINER_EXITED_BEFORE_READY")
            try:
                # Do not race official entrypoint's temporary initialization mysqld.
                final_process = self.call("exec", container, "/bin/cat", "/proc/1/comm", timeout=10).strip()
                if final_process == b"mysqld" and self.mysql(container, b"SELECT 1;").strip() == b"1":
                    return
            except backup.BackupError:
                pass
            if time.monotonic() >= deadline:
                raise backup.BackupError("MYSQL_CONTAINER_READY_TIMEOUT")
            time.sleep(1)

    def stop_owned(self, container, marker):
        value = json.loads(self.call("inspect", "--format", "{{json .Config.Labels}}", container))
        if not isinstance(value, dict) or value.get(LABEL) != marker:
            raise backup.BackupError("DOCKER_CONTAINER_OWNERSHIP_MISMATCH")
        self.call("stop", "--time", "30", container, timeout=45)


class ContainerMySqlClient(backup.MySqlClient):
    """Reuse metadata/fingerprint logic, but NEVER the host connection methods."""
    def __init__(self, driver, container):
        self.driver, self.container, self._case_mode = driver, resource_name(container), None

    def query(self, sql):
        return self.driver.mysql(self.container, sql.encode())

    def import_dump(self, schema, plaintext):
        backup._safe_schema(schema)
        self.driver.mysql(self.container, plaintext, schema=schema)

    def dump(self):
        raise backup.BackupError("CONTAINER_RESTORE_IS_NOT_A_BACKUP_SOURCE")


def run_container_restore(*, directory, artifact_name, source_report_name, mysql_image_id,
                          driver=None, environment=None):
    env = os.environ if environment is None else environment
    report = {"formatVersion": 1, "status": "FAILED", "stage": "approval", "startedAt": backup.utc_now(),
              "scope": "same-host-independent-docker-mysql-not-offsite-or-cross-region-recovery",
              "sourceReportSigned": False, "retained": True, "sourceDatabaseConnected": False,
              "fingerprintScope": "table membership, row counts and MySQL CHECKSUM EXTENDED; not per-row cryptographic or DDL comparison",
              "sourceDatabase": backup.SOURCE_DATABASE, "paidModelCalls": 0}
    private, report_name = None, None
    try:
        if env.get("EDU_ALLOW_CONTAINER_RESTORE") != "1":
            raise backup.BackupError("EXPLICIT_CONTAINER_RESTORE_APPROVAL_REQUIRED")
        report["stage"] = "authenticate-retained-artifact"
        private = backup.PrivateDirectory(Path(directory)).__enter__()
        marker = uuid.uuid4().hex
        report_name = "container_restore_" + marker + ".json"
        report["reportPath"] = str(private.path / report_name)
        plaintext, header, expected, source_mode, mode, tables = read_source_manifest(
            private, artifact_name, source_report_name)
        report.update(artifactPath=str(private.path / artifact_name), sourceReportPath=str(private.path / source_report_name),
                      encryptedArtifactSha256=hashlib.sha256(private.read(artifact_name, backup.MAX_ENVELOPE_BYTES)).hexdigest(),
                      authenticatedPlainSha256=header["plainSha256"], sourceCaseMode=source_mode, destinationCaseMode=mode,
                      expected=expected, artifactAuthenticated=True, sourceReportArtifactHashBound=True)
        driver = driver or DockerDriver()
        report["stage"] = "verify-local-immutable-image"
        report["imageId"] = driver.verify_image(mysql_image_id)
        if getattr(driver, "verified_child_id", None):
            report["imageResolvedChildId"] = driver.verified_child_id
        resources = {role: "edu-restore-" + marker + "-" + suffix for role, suffix in
                     (("container", "mysql"), ("initializer", "init"), ("data", "data"), ("secrets", "secrets"))}
        report["resources"] = resources
        report["stage"] = "require-all-resource-names-absent"
        driver.require_absent(resources)
        report["stage"] = "create-new-private-volumes"
        for role in ("data", "secrets"):
            driver.create_volume(resources[role], marker, role)
        report["stage"] = "initialize-new-secret-volume"
        driver.initialize_secret(resources, mysql_image_id, marker)
        report["stage"] = "start-isolated-mysql"
        driver.start_mysql(resources, mysql_image_id, marker, mode, header)
        driver.wait_ready(resources["container"])
        client = ContainerMySqlClient(driver, resources["container"])
        report["stage"] = "verify-destination-version-and-case-policy"
        version = client.query("SELECT VERSION();").strip().decode("ascii")
        if not re.fullmatch(r"9\.6\.0(?:[-+][A-Za-z0-9._-]+)?", version):
            raise backup.BackupError("DESTINATION_MYSQL_VERSION_MISMATCH")
        report["serverVersion"] = version
        if client.case_mode() != mode:
            raise backup.BackupError("DESTINATION_IDENTIFIER_CASE_POLICY_MISMATCH")
        target = "edu_restore_drill_" + report["startedAt"][:10].replace("-", "") + "_" + marker[:12]
        report["restoreDatabase"] = target
        report["stage"] = "require-new-target-schema"
        if client.schema_exists(target):
            raise backup.BackupError("RESTORE_SCHEMA_ALREADY_EXISTS")
        report["stage"] = "create-and-import-target"
        client.create_schema(target, header["defaultCharset"], header["defaultCollation"])
        client.import_dump(target, plaintext)
        report["stage"] = "verify-restored-metadata-and-fingerprint"
        restored_tables = client.metadata(target)
        defaults = client.schema_defaults(target)
        actual = {**client.fingerprint(target, restored_tables).summary(), **defaults.summary()}
        report["restored"] = actual
        if set(restored_tables) != tables or actual != expected:
            raise backup.BackupError("INDEPENDENT_RESTORE_FINGERPRINT_MISMATCH")
        report["stage"] = "stop-owned-container-retain-all-data"
        driver.stop_owned(resources["container"], marker)
        report.update(status="PASSED", stage="complete", containerStopped=True,
                      network="none", publishedPorts=False, credentialsInArguments=False)
    except Exception as error:
        report["errorType"] = error.code if isinstance(error, backup.BackupError) else type(error).__name__
    finally:
        report["completedAt"] = backup.utc_now()
        if private is not None:
            try:
                if report_name:
                    private.write_new(report_name, backup.canonical_json(report) + b"\n")
            except Exception as error:
                report.update(status="FAILED", reportWriteErrorType=(error.code if isinstance(error, backup.BackupError) else type(error).__name__))
            finally:
                private.__exit__(None, None, None)
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, default=backup.DEFAULT_DIRECTORY)
    parser.add_argument("--artifact", required=True, help="Retained .edubak leaf name, not a path")
    parser.add_argument("--source-report", required=True, help="Corresponding PASSED .json leaf name")
    parser.add_argument("--mysql-image-id", required=True, help="Reviewed local mysql:9.6.0 sha256 image ID")
    args = parser.parse_args()
    result = run_container_restore(directory=args.directory, artifact_name=args.artifact,
                                   source_report_name=args.source_report, mysql_image_id=args.mysql_image_id)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result["status"] == "PASSED" else 1)
