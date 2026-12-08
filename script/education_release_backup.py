"""Local encrypted MySQL backup and non-destructive isolated restore drill.

Run with agent-v2/.venv/bin/python, cryptography already installed there.
Requires EDU_ALLOW_BACKUP_RESTORE=1 and MYSQL_PWD in the environment. The
server, port and source database are constants, not caller-supplied URLs.
Artifacts/key/report stay outside Git in a private directory. No plaintext
temporary file, DROP, overwrite, cleanup, model call or application DB switch.

This is a local isolated-schema drill, not an independent production recovery
environment. Full dumps are intentionally limited to 256 MiB plaintext in RAM.
Views, triggers, routines, events and non-InnoDB tables are unsupported and
cause a preflight failure rather than silently being omitted.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import selectors
import stat
import struct
import subprocess
import sys
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Iterable
import uuid

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


SOURCE_DATABASE = "ruoyi-vue-pro"
DEFAULT_DIRECTORY = Path.home() / ".local" / "share" / "smart-education-backups"
REPOSITORY_DIRECTORY = Path(__file__).resolve().parents[1]
KEY_NAME = "backup-key-v1.bin"
MAGIC = b"EDU-MYSQL-BACKUP\x01"
MAX_HEADER_BYTES = 4096
MAX_PLAINTEXT_BYTES = 256 * 1024 * 1024
NONCE_BYTES = 12
TAG_BYTES = 16
MAX_ENVELOPE_BYTES = len(MAGIC) + 4 + MAX_HEADER_BYTES + NONCE_BYTES + MAX_PLAINTEXT_BYTES + TAG_BYTES
TARGET_PATTERN = re.compile(r"edu_restore_drill_[0-9]{8}_[0-9a-f]{12}\Z")
HASH_PATTERN = re.compile(r"[0-9a-f]{64}\Z")
LEAF_PATTERN = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,180}\Z")
UTC_PATTERN = re.compile(r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{6}Z\Z")
NUMBER_PATTERN = re.compile(r"(?:0[xX][0-9a-fA-F]+|0[bB][01]+|[0-9]+(?:\.[0-9]*)?(?:[eE][+-]?[0-9]+)?)")
ASCII_IDENTIFIER_LOWER = str.maketrans("ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz")
IMPORT_SQL_INIT = "SET SESSION sql_mode='NO_AUTO_VALUE_ON_ZERO'"


class BackupError(RuntimeError):
    """Only constant, non-sensitive codes may enter reports."""
    def __init__(self, code: str):
        self.code = code
        super().__init__(code)


@dataclass(frozen=True)
class SchemaDefaults:
    character_set: str
    collation: str

    def __post_init__(self):
        # This drill supports the actual source charset, not generic arbitrary SQL identifiers.
        if (self.character_set != "utf8mb4" or not isinstance(self.collation, str)
                or not re.fullmatch(r"utf8mb4_[a-z0-9_]{1,56}", self.collation)):
            raise BackupError("UNSUPPORTED_SCHEMA_DEFAULTS")

    def summary(self):
        return {"defaultCharset": self.character_set, "defaultCollation": self.collation}


def utc_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%fZ")


def canonical_json(value) -> bytes:
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True).encode("ascii")


def _key_check(key: bytes) -> None:
    if not isinstance(key, bytes) or len(key) != 32:
        raise BackupError("INVALID_BACKUP_KEY")


def encrypt_backup(plaintext: bytes, key: bytes, created_at: str, *, schema_defaults: SchemaDefaults,
                   max_bytes=MAX_PLAINTEXT_BYTES) -> bytes:
    _key_check(key)
    if not isinstance(plaintext, bytes) or not 0 < len(plaintext) <= min(max_bytes, MAX_PLAINTEXT_BYTES):
        raise BackupError("PLAINTEXT_SIZE_LIMIT")
    header = {
        "formatVersion": 1, "algorithm": "AES-256-GCM", "sourceDatabase": SOURCE_DATABASE,
        "createdAt": created_at, "plainSize": len(plaintext),
        "plainSha256": hashlib.sha256(plaintext).hexdigest(),
        **schema_defaults.summary(),
    }
    _validate_header(header)
    encoded = canonical_json(header)
    prefix = MAGIC + struct.pack(">I", len(encoded)) + encoded
    nonce = os.urandom(NONCE_BYTES)
    return prefix + nonce + AESGCM(key).encrypt(nonce, plaintext, prefix)


def _validate_header(header: dict) -> None:
    expected = {"formatVersion", "algorithm", "sourceDatabase", "createdAt", "plainSize", "plainSha256",
                "defaultCharset", "defaultCollation"}
    if (not isinstance(header, dict) or set(header) != expected
            or type(header["formatVersion"]) is not int or header["formatVersion"] != 1
            or header["algorithm"] != "AES-256-GCM" or header["sourceDatabase"] != SOURCE_DATABASE
            or type(header["plainSize"]) is not int or not 0 < header["plainSize"] <= MAX_PLAINTEXT_BYTES
            or not isinstance(header["plainSha256"], str) or not HASH_PATTERN.fullmatch(header["plainSha256"])
            or not isinstance(header["createdAt"], str) or not UTC_PATTERN.fullmatch(header["createdAt"])):
        raise BackupError("INVALID_ENVELOPE_HEADER")
    SchemaDefaults(header["defaultCharset"], header["defaultCollation"])
    try:
        datetime.strptime(header["createdAt"], "%Y-%m-%dT%H:%M:%S.%fZ")
    except ValueError:
        raise BackupError("INVALID_ENVELOPE_HEADER") from None


def decrypt_backup(envelope: bytes, key: bytes, *, max_bytes=MAX_PLAINTEXT_BYTES) -> tuple[bytes, dict]:
    _key_check(key)
    if (not isinstance(envelope, bytes) or len(envelope) > MAX_ENVELOPE_BYTES
            or len(envelope) < len(MAGIC) + 4 + NONCE_BYTES + TAG_BYTES
            or not envelope.startswith(MAGIC)):
        raise BackupError("INVALID_ENVELOPE")
    header_length = struct.unpack(">I", envelope[len(MAGIC):len(MAGIC) + 4])[0]
    if not 0 < header_length <= MAX_HEADER_BYTES:
        raise BackupError("ENVELOPE_HEADER_SIZE_LIMIT")
    start = len(MAGIC) + 4
    end = start + header_length
    if end + NONCE_BYTES + TAG_BYTES > len(envelope):
        raise BackupError("INVALID_ENVELOPE")
    try:
        header = json.loads(envelope[start:end].decode("ascii"))
    except (ValueError, UnicodeError, RecursionError):
        raise BackupError("INVALID_ENVELOPE_HEADER") from None
    _validate_header(header)
    # Canonical encoding also rejects duplicate keys, extra whitespace and ambiguous representations.
    if canonical_json(header) != envelope[start:end]:
        raise BackupError("NONCANONICAL_ENVELOPE_HEADER")
    if header["plainSize"] > min(max_bytes, MAX_PLAINTEXT_BYTES):
        raise BackupError("PLAINTEXT_SIZE_LIMIT")
    ciphertext = envelope[end + NONCE_BYTES:]
    if len(ciphertext) != header["plainSize"] + TAG_BYTES:
        raise BackupError("INVALID_ENVELOPE_SIZE")
    try:
        plaintext = AESGCM(key).decrypt(envelope[end:end + NONCE_BYTES], ciphertext, envelope[:end])
    except InvalidTag:
        raise BackupError("AUTHENTICATION_FAILED") from None
    if len(plaintext) != header["plainSize"] or not hmac.compare_digest(
            hashlib.sha256(plaintext).hexdigest(), header["plainSha256"]):
        raise BackupError("PLAINTEXT_HASH_MISMATCH")
    return plaintext, header


def _safe_schema(name: str, *, source_allowed=False) -> str:
    if source_allowed and name == SOURCE_DATABASE:
        return name
    if not isinstance(name, str) or not TARGET_PATTERN.fullmatch(name) or name == SOURCE_DATABASE:
        raise BackupError("UNSAFE_RESTORE_SCHEMA")
    return name


def _identifier(value: str) -> str:
    if (not isinstance(value, str) or not value or len(value) > 64
            or any(ord(char) < 32 or ord(char) == 127 for char in value)):
        raise BackupError("INVALID_TABLE_IDENTIFIER")
    return "`" + value.replace("`", "``") + "`"


def normalize_identifier(value: str, case_mode: int) -> str:
    if type(case_mode) is not int or case_mode not in {0, 1, 2}:
        raise BackupError("UNSUPPORTED_IDENTIFIER_CASE_MODE")
    # Match the server's ASCII table-name policy without broad Unicode casefolding.
    return value.translate(ASCII_IDENTIFIER_LOWER) if case_mode in {1, 2} else value


class PrivateDirectory:
    """Private directory anchored by dirfd. File operations never follow symlinks."""
    def __init__(self, path: Path):
        self.path = Path(path)
        self.fd = None

    def __enter__(self):
        if not self.path.is_absolute() or ".." in self.path.parts:
            raise BackupError("UNSAFE_BACKUP_DIRECTORY")
        if self.path.resolve().is_relative_to(REPOSITORY_DIRECTORY):
            raise BackupError("BACKUP_DIRECTORY_INSIDE_REPOSITORY")
        for component in [*reversed(self.path.parents), self.path]:
            try:
                info = component.lstat()
            except FileNotFoundError:
                continue
            if stat.S_ISLNK(info.st_mode):
                raise BackupError("SYMLINK_BACKUP_PATH")
        self.path.mkdir(mode=0o700, parents=True, exist_ok=True)
        try:
            self.fd = os.open(self.path, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
            info = os.fstat(self.fd)
            if info.st_uid != os.getuid() or stat.S_IMODE(info.st_mode) != 0o700:
                raise BackupError("UNSAFE_BACKUP_DIRECTORY_PERMISSIONS")
        except Exception:
            self.__exit__(None, None, None)
            raise
        return self

    def __exit__(self, *_):
        if self.fd is not None:
            os.close(self.fd)
            self.fd = None

    @staticmethod
    def _leaf(name):
        if not isinstance(name, str) or not LEAF_PATTERN.fullmatch(name) or name in {".", ".."}:
            raise BackupError("UNSAFE_ARTIFACT_NAME")

    @staticmethod
    def _file(info):
        if (not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid()
                or stat.S_IMODE(info.st_mode) != 0o600 or info.st_nlink != 1):
            raise BackupError("UNSAFE_ARTIFACT_PERMISSIONS")

    def read(self, name: str, maximum: int) -> bytes:
        self._leaf(name)
        try:
            fd = os.open(name, os.O_RDONLY | os.O_NOFOLLOW, dir_fd=self.fd)
        except FileNotFoundError:
            raise
        except OSError:
            raise BackupError("UNSAFE_ARTIFACT_PATH") from None
        try:
            info = os.fstat(fd)
            self._file(info)
            if info.st_size > maximum:
                raise BackupError("ARTIFACT_SIZE_LIMIT")
            data = bytearray()
            while True:
                chunk = os.read(fd, min(65536, maximum - len(data) + 1))
                if not chunk:
                    break
                data.extend(chunk)
                if len(data) > maximum:
                    raise BackupError("ARTIFACT_SIZE_LIMIT")
            return bytes(data)
        finally:
            os.close(fd)

    def write_new(self, name: str, value: bytes):
        self._leaf(name)
        # Exclusive creation: never truncate, replace, rename or delete existing material.
        fd = os.open(name, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600, dir_fd=self.fd)
        try:
            self._file(os.fstat(fd))
            view = memoryview(value)
            while view:
                written = os.write(fd, view[:65536])
                if written <= 0:
                    raise BackupError("ARTIFACT_WRITE_FAILED")
                view = view[written:]
            os.fsync(fd)
        finally:
            os.close(fd)
        os.fsync(self.fd)

    def key(self) -> bytes:
        try:
            key = self.read(KEY_NAME, 32)
        except FileNotFoundError:
            try:
                self.write_new(KEY_NAME, os.urandom(32))
            except FileExistsError:
                pass  # Another authorized drill created it; still validate its safety below.
            key = self.read(KEY_NAME, 32)
        _key_check(key)
        return key


@dataclass(frozen=True)
class Token:
    kind: str
    value: str


def _sql_tokens(sql: str) -> Iterable[Token]:
    """Lexical validation, not regex over private row text. Large literals are not retained."""
    index, length = 0, len(sql)
    while index < length:
        char = sql[index]
        if char.isspace():
            index += 1
            continue
        if char == "#" or sql.startswith("--", index) and (index + 2 == length or sql[index + 2].isspace()):
            newline = sql.find("\n", index)
            index = length if newline == -1 else newline + 1
            continue
        if sql.startswith("/*", index):
            end = sql.find("*/", index + 2)
            if end < 0:
                raise BackupError("DUMP_UNTERMINATED_COMMENT")
            body = sql[index + 2:end]
            if body.startswith("!"):
                body = re.sub(r"^!\d{0,6}\s*", "", body)
                yield from _sql_tokens(body)
            index = end + 2
            continue
        if char in {"'", '"', "`"}:
            quote, index = char, index + 1
            value = []
            count = 0
            while index < length:
                current = sql[index]
                if current == quote:
                    if index + 1 < length and sql[index + 1] == quote:
                        if count < 256:
                            value.append(quote)
                        count += 1
                        index += 2
                        continue
                    index += 1
                    break
                if current == "\\" and quote != "`":
                    if index + 1 >= length:
                        raise BackupError("DUMP_UNTERMINATED_STRING")
                    if count < 256:
                        value.append(sql[index:index + 2])
                    count += 2
                    index += 2
                else:
                    if count < 256:
                        value.append(current)
                    count += 1
                    index += 1
            else:
                raise BackupError("DUMP_UNTERMINATED_STRING")
            if quote == "`" and count > 64:
                raise BackupError("INVALID_TABLE_IDENTIFIER")
            yield Token("identifier" if quote == "`" else "string", "".join(value))
            continue
        if char == "\\":
            raise BackupError("DUMP_CLIENT_COMMAND")
        if char.isalpha() or char == "_":
            end = index + 1
            while end < length and (sql[end].isalnum() or sql[end] in {"_", "$"}):
                end += 1
            yield Token("word", sql[index:end])
            index = end
            continue
        if char in "0123456789":
            match = NUMBER_PATTERN.match(sql, index)
            end = match.end()
            yield Token("number", sql[index:min(end, index + 32)])
            index = end
            continue
        yield Token("symbol", char)
        index += 1


def _validate_set(tokens: list[Token]) -> None:
    """Only mysqldump's save/restore session variables, not arbitrary SET expressions."""
    names = {"CHARACTER_SET_CLIENT", "CHARACTER_SET_RESULTS", "COLLATION_CONNECTION", "TIME_ZONE",
             "UNIQUE_CHECKS", "FOREIGN_KEY_CHECKS", "SQL_MODE", "SQL_NOTES"}
    saved = {"OLD_" + value for value in names} | {"SAVED_CS_CLIENT", "SAVED_CS_RESULTS", "SAVED_CS_CONNECTION",
                                                  "SAVED_COL_CONNECTION", "SAVE_TIME_ZONE", "SAVED_SQL_MODE"}
    if len(tokens) == 3 and [token.value.upper() for token in tokens] == ["SET", "NAMES", "UTF8MB4"]:
        return
    pos = 1
    while pos < len(tokens):
        if tokens[pos].value == "@":
            pos += 1
            allowed_left = saved
        else:
            allowed_left = names
        if pos >= len(tokens) or tokens[pos].kind != "word" or tokens[pos].value.upper() not in allowed_left:
            raise BackupError("DUMP_UNSUPPORTED_SET")
        left = tokens[pos].value.upper()
        pos += 1
        if pos >= len(tokens) or tokens[pos].value != "=":
            raise BackupError("DUMP_UNSUPPORTED_SET")
        pos += 1
        if pos >= len(tokens):
            raise BackupError("DUMP_UNSUPPORTED_SET")
        value = tokens[pos]
        if value.value == "@":
            pos += 1
            if pos < len(tokens) and tokens[pos].value == "@":
                pos += 1
                allowed_reference = names
            else:
                allowed_reference = saved
            if pos >= len(tokens) or tokens[pos].kind != "word" or tokens[pos].value.upper() not in allowed_reference:
                raise BackupError("DUMP_UNSUPPORTED_SET")
            pos += 1
        elif value.kind == "number" and value.value in {"0", "1"} and left in {"UNIQUE_CHECKS", "FOREIGN_KEY_CHECKS", "SQL_NOTES"}:
            pos += 1
        elif value.kind == "word" and value.value.upper() == "UTF8MB4" and left == "CHARACTER_SET_CLIENT":
            pos += 1
        elif value.kind == "string" and (left, value.value) in {("SQL_MODE", "NO_AUTO_VALUE_ON_ZERO"), ("TIME_ZONE", "+00:00")}:
            pos += 1
        else:
            raise BackupError("DUMP_UNSUPPORTED_SET")
        if pos == len(tokens):
            return
        if tokens[pos].value != ",":
            raise BackupError("DUMP_UNSUPPORTED_SET")
        pos += 1
        if pos == len(tokens):
            raise BackupError("DUMP_UNSUPPORTED_SET")
    raise BackupError("DUMP_UNSUPPORTED_SET")


@dataclass(frozen=True)
class _DumpTables:
    names: tuple[str, ...]
    exact_references_valid: bool

    def resolve(self, case_mode: int) -> set[str]:
        normalize_identifier('', case_mode)
        names = {normalize_identifier(name, case_mode) for name in self.names}
        if len(names) != len(self.names):
            raise BackupError('DUMP_DUPLICATE_TABLE')
        if case_mode == 0 and not self.exact_references_valid:
            raise BackupError('DUMP_UNSUPPORTED_SQL')
        return names


def _parse_dump(plaintext: bytes) -> _DumpTables:
    """Check SQL safety once, without needing a server or assuming its case mode."""
    if not 0 < len(plaintext) <= MAX_PLAINTEXT_BYTES:
        raise BackupError("PLAINTEXT_SIZE_LIMIT")
    try:
        sql = plaintext.decode("utf-8")
    except UnicodeError:
        raise BackupError("DUMP_ENCODING_INVALID") from None
    if "\x00" in sql:
        raise BackupError("DUMP_ENCODING_INVALID")
    tables, prefix, previous = set(), [], []
    folded_tables, exact_references_valid = set(), True
    set_tokens = []
    position, engine_pending, engine_count = 0, 0, 0
    insert_literal_prefix = None
    insert_after_null = False
    forbidden = {"USE", "DROP", "DELETE", "UPDATE", "REPLACE", "TRUNCATE", "ALTER", "RENAME",
                 "LOAD", "CALL", "PREPARE", "EXECUTE", "SOURCE", "SYSTEM", "DELIMITER", "GRANT",
                 "REVOKE", "OUTFILE", "DUMPFILE", "TABLESPACE", "TRIGGER", "PROCEDURE", "FUNCTION",
                 "EVENT", "VIEW", "ANALYZE", "INSTALL", "UNINSTALL", "HANDLER"}

    def finish():
        nonlocal prefix, previous, set_tokens, position, engine_pending, engine_count
        nonlocal insert_literal_prefix, insert_after_null
        nonlocal exact_references_valid
        if not prefix:
            return
        words = [token.value.upper() for token in prefix]
        first = words[0]
        if first == "CREATE":
            if (len(prefix) < 4 or words[1] != "TABLE" or prefix[2].kind not in {"identifier", "word"}
                    or words[3] != "("):
                raise BackupError("DUMP_UNSUPPORTED_SQL")
            name = prefix[2].value
            _identifier(name)
            if name in tables:
                raise BackupError("DUMP_DUPLICATE_TABLE")
            if engine_pending or engine_count != 1:
                raise BackupError("DUMP_NON_INNODB_TABLE")
            tables.add(name)
            folded_tables.add(normalize_identifier(name, 2))
        elif first == "INSERT":
            if (len(prefix) < 4 or words[1] != "INTO" or prefix[2].kind not in {'identifier', 'word'}
                    or normalize_identifier(prefix[2].value, 2) not in folded_tables or words[3] != "VALUES"):
                raise BackupError("DUMP_UNSUPPORTED_SQL")
            exact_references_valid = exact_references_valid and prefix[2].value in tables
            if insert_literal_prefix is not None:
                raise BackupError("DUMP_UNSUPPORTED_INSERT_VALUE")
        elif first == "SET":
            _validate_set(set_tokens)
        else:
            raise BackupError("DUMP_UNSUPPORTED_SQL")
        prefix, previous, set_tokens = [], [], []
        position, engine_pending, engine_count = 0, 0, 0
        insert_literal_prefix, insert_after_null = None, False

    for token in _sql_tokens(sql):
        if token.kind == "symbol" and token.value == ";":
            finish()
            continue
        if len(prefix) < 8:
            prefix.append(token)
        position += 1
        if prefix[0].value.upper() == "CREATE":
            if token.kind == "word" and token.value.upper() in {
                    "DIRECTORY", "CONNECTION", "TABLESPACE", "ENCRYPTION", "ENGINE_ATTRIBUTE",
                    "SECONDARY_ENGINE", "SECONDARY_ENGINE_ATTRIBUTE"}:
                raise BackupError("DUMP_EXTERNAL_TABLE_OPTIONS")
            if engine_pending == 1:
                if token.kind != "symbol" or token.value != "=":
                    raise BackupError("DUMP_NON_INNODB_TABLE")
                engine_pending = 2
            elif engine_pending == 2:
                if token.kind != "word" or token.value.upper() != "INNODB":
                    raise BackupError("DUMP_NON_INNODB_TABLE")
                engine_count += 1
                engine_pending = 0
            elif token.kind == "word" and token.value.upper() == "ENGINE":
                engine_pending = 1
        elif prefix[0].value.upper() == "INSERT" and position > 4:
            # Native mysqldump VALUES contain literal data, never arbitrary function
            # calls, identifiers, subqueries, variables or executable expressions.
            if insert_literal_prefix is not None:
                if token.kind != "string":
                    raise BackupError("DUMP_UNSUPPORTED_INSERT_VALUE")
                insert_literal_prefix = None
            elif insert_after_null:
                if token.kind != "symbol" or token.value not in {",", ")"}:
                    raise BackupError("DUMP_UNSUPPORTED_INSERT_VALUE")
                insert_after_null = False
            elif token.kind == "word":
                if token.value.upper() == "NULL":
                    insert_after_null = True
                elif token.value.upper() in {"_BINARY", "X", "B", "N", "_UTF8MB4"}:
                    insert_literal_prefix = token.value.upper()
                else:
                    raise BackupError("DUMP_UNSUPPORTED_INSERT_VALUE")
            elif token.kind not in {"number", "string"} and not (
                    token.kind == "symbol" and token.value in {"(", ")", ",", "+", "-"}):
                raise BackupError("DUMP_UNSUPPORTED_INSERT_VALUE")
        ddl_reference_action = (prefix[0].value.upper() == "CREATE" and previous
                                and previous[-1].value.upper() == "ON" and token.value.upper() in {"UPDATE", "DELETE"})
        if token.kind == "word" and token.value.upper() in forbidden and not ddl_reference_action:
            raise BackupError("DUMP_FORBIDDEN_SQL")
        if token.kind == "word" and token.value.upper() in {"GLOBAL", "PERSIST", "PERSIST_ONLY", "PASSWORD", "SELECT"}:
            raise BackupError("DUMP_FORBIDDEN_SQL")
        if len(previous) == 2 and previous[0].kind in {"identifier", "word"} and previous[1].value == "." and token.kind in {"identifier", "word"}:
            raise BackupError("DUMP_CROSS_SCHEMA_REFERENCE")
        if prefix[0].value.upper() == "SET":
            set_tokens.append(token)
            if len(set_tokens) > 128:
                raise BackupError("DUMP_UNSUPPORTED_SQL")
        previous = (previous + [token])[-2:]
    if prefix:
        raise BackupError("DUMP_UNTERMINATED_STATEMENT")
    if not tables:
        raise BackupError("DUMP_TABLE_MANIFEST_MISMATCH")
    return _DumpTables(tuple(sorted(tables)), exact_references_valid)


def validate_dump(plaintext: bytes, expected_tables: Iterable[str] | None = None, *, case_mode=0) -> set[str]:
    normalize_identifier('', case_mode)
    tables = _parse_dump(plaintext).resolve(case_mode)
    if expected_tables is not None and tables != {normalize_identifier(name, case_mode) for name in expected_tables}:
        raise BackupError('DUMP_TABLE_MANIFEST_MISMATCH')
    return tables


class ProcessRunner:
    """Bound stdout and drain stderr without retaining or printing private diagnostics."""
    def run(self, arguments: list[str], *, input_data: bytes | None = None,
            maximum=MAX_PLAINTEXT_BYTES, timeout=300) -> bytes:
        process = subprocess.Popen(arguments, stdin=subprocess.PIPE if input_data is not None else subprocess.DEVNULL,
                                   stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0)
        selector = selectors.DefaultSelector()
        selector.register(process.stdout, selectors.EVENT_READ, "out")
        selector.register(process.stderr, selectors.EVENT_READ, "err")
        if input_data is not None:
            if input_data:
                selector.register(process.stdin, selectors.EVENT_WRITE, "in")
            else:
                process.stdin.close()
        output, offset = bytearray(), 0
        deadline = time.monotonic() + timeout
        try:
            while selector.get_map():
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise BackupError("MYSQL_COMMAND_TIMEOUT")
                for key, _events in selector.select(timeout=min(remaining, 1)):
                    if key.data == "in":
                        try:
                            written = os.write(key.fileobj.fileno(), memoryview(input_data)[offset:offset + 65536])
                            offset += written
                        except BrokenPipeError:
                            selector.unregister(key.fileobj)
                            key.fileobj.close()
                            continue
                        if offset == len(input_data):
                            selector.unregister(key.fileobj)
                            key.fileobj.close()
                    else:
                        data = os.read(key.fileobj.fileno(), 65536)
                        if not data:
                            selector.unregister(key.fileobj)
                            continue
                        if key.data == "out":
                            if len(output) + len(data) > maximum:
                                raise BackupError("MYSQL_OUTPUT_SIZE_LIMIT")
                            output.extend(data)
                        # stderr is deliberately discarded, including credentials/row values.
            code = process.wait(timeout=max(0.01, deadline - time.monotonic()))
            if code != 0:
                raise BackupError("MYSQL_COMMAND_FAILED")
            return bytes(output)
        except subprocess.TimeoutExpired:
            raise BackupError("MYSQL_COMMAND_TIMEOUT") from None
        finally:
            selector.close()
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=3)
            for pipe in (process.stdin, process.stdout, process.stderr):
                if pipe is not None and not pipe.closed:
                    pipe.close()


@dataclass(frozen=True)
class Fingerprint:
    tables: tuple[tuple[str, int, int], ...]

    def summary(self) -> dict:
        return {"tableCount": len(self.tables), "rowCount": sum(row[1] for row in self.tables),
                "fingerprintSha256": hashlib.sha256(canonical_json(self.tables)).hexdigest()}


class MySqlClient:
    def __init__(self, runner=None):
        self.runner = runner or ProcessRunner()
        # Do not honor arbitrary command URLs, login paths, host/port or source DB environment variables.
        self.mysql = self._cli("mysql")
        self.mysqldump = self._cli("mysqldump")
        self._case_mode = None

    @staticmethod
    def _cli(name):
        for directory in ("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin"):
            path = Path(directory) / name
            if path.is_file() and os.access(path, os.X_OK):
                return str(path)
        raise BackupError("MYSQL_CLI_UNAVAILABLE")

    @staticmethod
    def _connection(*, connect_timeout=True):
        # mysql supports --connect-timeout; native mysqldump 9.6 does not.
        # The complete dump subprocess is still bounded by ProcessRunner.
        return ["--no-defaults", "--no-login-paths", "--protocol=TCP", "--host=127.0.0.1",
                "--port=3306", "--user=root", *(["--connect-timeout=5"] if connect_timeout else []),
                "--ssl-mode=REQUIRED", "--default-character-set=utf8mb4"]

    def query(self, sql: str) -> bytes:
        return self.runner.run([self.mysql, *self._connection(), "--batch", "--raw", "--skip-column-names", "--silent",
                                "--binary-mode=1", "--local-infile=0"], input_data=sql.encode(), maximum=2 * 1024 * 1024)

    def case_mode(self) -> int:
        if self._case_mode is None:
            raw = self.query("SELECT @@lower_case_table_names;").strip()
            if raw not in {b"0", b"1", b"2"}:
                raise BackupError("UNSUPPORTED_IDENTIFIER_CASE_MODE")
            self._case_mode = int(raw)
        return self._case_mode

    def metadata(self, schema: str) -> tuple[str, ...]:
        _safe_schema(schema, source_allowed=True)
        escaped = schema.replace("'", "''")
        query = (
            "SELECT JSON_OBJECT('tables',COALESCE((SELECT JSON_ARRAYAGG(JSON_OBJECT('name',TABLE_NAME,'engine',ENGINE)) "
            "FROM information_schema.tables WHERE table_schema='" + escaped + "' AND table_type='BASE TABLE'),JSON_ARRAY()),"
            "'views',(SELECT COUNT(*) FROM information_schema.views WHERE table_schema='" + escaped + "'),"
            "'triggers',(SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema='" + escaped + "'),"
            "'routines',(SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema='" + escaped + "'),"
            "'events',(SELECT COUNT(*) FROM information_schema.events WHERE event_schema='" + escaped + "'));"
        )
        try:
            value = json.loads(self.query(query))
            if set(value) != {"tables", "views", "triggers", "routines", "events"}:
                raise ValueError()
            if any(type(value[k]) is not int or value[k] != 0 for k in ("views", "triggers", "routines", "events")):
                raise BackupError("UNSUPPORTED_DATABASE_OBJECTS")
            tables = value["tables"]
            if not isinstance(tables, list) or not tables:
                raise BackupError("EMPTY_DATABASE")
            names = []
            for row in tables:
                _identifier(row["name"])
                if row["engine"] != "InnoDB":
                    raise BackupError("NON_INNODB_TABLE")
                names.append(row["name"])
            names = [normalize_identifier(name, self.case_mode()) for name in names]
            if len(set(names)) != len(names):
                raise ValueError()
            return tuple(sorted(names))
        except (ValueError, TypeError, KeyError, UnicodeError):
            raise BackupError("INVALID_DATABASE_METADATA") from None

    def schema_defaults(self, schema: str) -> SchemaDefaults:
        _safe_schema(schema, source_allowed=True)
        escaped = schema.replace("'", "''")
        try:
            value = json.loads(self.query(
                "SELECT JSON_OBJECT('defaultCharset',DEFAULT_CHARACTER_SET_NAME,'defaultCollation',DEFAULT_COLLATION_NAME) "
                "FROM information_schema.schemata WHERE schema_name='" + escaped + "';"))
            if not isinstance(value, dict) or set(value) != {"defaultCharset", "defaultCollation"}:
                raise ValueError()
            return SchemaDefaults(value["defaultCharset"], value["defaultCollation"])
        except (ValueError, TypeError, KeyError, UnicodeError):
            raise BackupError("INVALID_SCHEMA_DEFAULTS_RESPONSE") from None

    def fingerprint(self, schema: str, tables: Iterable[str]) -> Fingerprint:
        _safe_schema(schema, source_allowed=True)
        case_mode = self.case_mode()
        names = tuple(sorted(normalize_identifier(name, case_mode) for name in tables))
        if len(set(names)) != len(names):
            raise BackupError("INVALID_FINGERPRINT_MANIFEST")
        commands = []
        for index, table in enumerate(names):
            qualified = _identifier(schema) + "." + _identifier(table)
            commands.extend([f"SELECT CONCAT('ROWCOUNT:{index}:',COUNT(*)) FROM {qualified};",
                             f"CHECKSUM TABLE {qualified} EXTENDED;"])
        lines = self.query("\n".join(commands)).decode("utf-8").splitlines()
        if len(lines) != 2 * len(names):
            raise BackupError("INVALID_FINGERPRINT_RESPONSE")
        entries = []
        for index, name in enumerate(names):
            count_prefix = f"ROWCOUNT:{index}:"
            count = lines[index * 2]
            returned = lines[index * 2 + 1].rsplit("\t", 1)
            if (len(returned) != 2 or normalize_identifier(returned[0], case_mode) != normalize_identifier(schema + "." + name, case_mode)
                    or not count.startswith(count_prefix) or not count[len(count_prefix):].isdigit() or not returned[1].isdigit()):
                raise BackupError("INVALID_FINGERPRINT_RESPONSE")
            entries.append((name, int(count[len(count_prefix):]), int(returned[1])))
        return Fingerprint(tuple(entries))

    def dump(self) -> bytes:
        arguments = [self.mysqldump, *self._connection(connect_timeout=False), "--single-transaction", "--quick", "--hex-blob",
                     "--skip-comments", "--set-gtid-purged=OFF", "--no-tablespaces", "--column-statistics=0",
                     "--skip-add-drop-table", "--skip-add-locks", "--skip-lock-tables", "--skip-disable-keys",
                     "--routines", "--events", "--triggers", SOURCE_DATABASE]
        return self.runner.run(arguments, maximum=MAX_PLAINTEXT_BYTES)

    def schema_exists(self, schema: str) -> bool:
        _safe_schema(schema)
        value = self.query(f"SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='{schema}';").strip()
        if value not in {b"0", b"1"}:
            raise BackupError("INVALID_SCHEMA_EXISTENCE_RESPONSE")
        return value == b"1"

    def create_schema(self, schema: str, character_set: str, collation: str):
        _safe_schema(schema)
        defaults = SchemaDefaults(character_set, collation)
        # No IF NOT EXISTS: a concurrent creator must fail, never import into its schema.
        self.query(f"CREATE DATABASE {_identifier(schema)} CHARACTER SET {_identifier(defaults.character_set)} "
                   f"COLLATE {_identifier(defaults.collation)};")

    def import_dump(self, schema: str, plaintext: bytes):
        _safe_schema(schema)
        self.runner.run([self.mysql, *self._connection(), "--binary-mode=1", "--local-infile=0",
                         "--init-command=" + IMPORT_SQL_INIT, "--skip-reconnect",
                         "--batch", "--raw", "--silent", "--database=" + schema],
                        input_data=plaintext, maximum=2 * 1024 * 1024)


def restore_authenticated(envelope: bytes, key: bytes, client, target_schema: str, *, on_stage=None) -> tuple[dict, set[str]]:
    """Authenticate and validate before the first schema existence/CREATE/import call."""
    notify = on_stage or (lambda _stage: None)
    notify("authenticate-backup")
    plaintext, header = decrypt_backup(envelope, key)
    notify("validate-authenticated-sql")
    _safe_schema(target_schema)
    # Reject unauthenticated/unsafe input without even querying the destination.
    # Resolve identifiers only after the database-independent safety pass. This
    # supports real LCTN2 CREATE/INSERT spelling differences without weakening
    # case-sensitive targets, querying unsafe SQL, or parsing the dump twice.
    parsed = _parse_dump(plaintext)
    tables = parsed.resolve(client.case_mode())
    notify("restore-schema-existence")
    if client.schema_exists(target_schema):
        raise BackupError("RESTORE_SCHEMA_ALREADY_EXISTS")
    notify("create-isolated-schema")
    client.create_schema(target_schema, header["defaultCharset"], header["defaultCollation"])
    notify("import-isolated-schema")
    client.import_dump(target_schema, plaintext)
    return header, tables


def run_release_drill(*, directory=DEFAULT_DIRECTORY, client=None, environment=None) -> dict:
    env = os.environ if environment is None else environment
    started = utc_now()
    report = {"formatVersion": 1, "status": "FAILED", "stage": "approval", "startedAt": started,
              "sourceDatabase": SOURCE_DATABASE, "scope": "local-isolated-schema-not-independent-recovery-environment",
              "retained": True, "timingsSeconds": {}}
    private = None
    report_name = None
    clock = time.perf_counter()

    def stage(name):
        nonlocal clock
        now = time.perf_counter()
        report["timingsSeconds"][report["stage"]] = round(now - clock, 6)
        report["stage"], clock = name, now

    try:
        if env.get("EDU_ALLOW_BACKUP_RESTORE") != "1":
            raise BackupError("EXPLICIT_APPROVAL_REQUIRED")
        if not env.get("MYSQL_PWD"):
            raise BackupError("MYSQL_PASSWORD_REQUIRED")
        stage("private-storage")
        private = PrivateDirectory(Path(directory)).__enter__()
        suffix = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%S") + "_" + uuid.uuid4().hex[:12]
        artifact_name, report_name = "education_" + suffix + ".edubak", "report_" + suffix + ".json"
        report.update(backupPath=str(private.path / artifact_name), keyPath=str(private.path / KEY_NAME),
                      reportPath=str(private.path / report_name))
        key = private.key()
        client = client or MySqlClient()
        stage("source-preflight")
        source_tables = client.metadata(SOURCE_DATABASE)
        case_mode = client.case_mode()
        report["lowerCaseTableNames"] = case_mode
        source_defaults = client.schema_defaults(SOURCE_DATABASE)
        before = client.fingerprint(SOURCE_DATABASE, source_tables)
        report["sourceBefore"] = {**before.summary(), **source_defaults.summary()}
        stage("single-transaction-dump")
        plaintext = client.dump()
        validate_dump(plaintext, source_tables, case_mode=case_mode)
        report["plaintextBytes"] = len(plaintext)
        report["plaintextSha256"] = hashlib.sha256(plaintext).hexdigest()
        stage("encrypt-and-retain")
        envelope = encrypt_backup(plaintext, key, started, schema_defaults=source_defaults)
        private.write_new(artifact_name, envelope)
        report["encryptedBytes"] = len(envelope)
        report["encryptedSha256"] = hashlib.sha256(envelope).hexdigest()
        # Restore the bytes actually retained on disk, not just a successful in-memory encrypt call.
        retained = private.read(artifact_name, MAX_ENVELOPE_BYTES)
        stage("authenticate-and-restore")
        target = "edu_restore_drill_" + datetime.now(timezone.utc).strftime("%Y%m%d") + "_" + uuid.uuid4().hex[:12]
        report["restoreDatabase"] = target
        restore_authenticated(retained, key, client, target, on_stage=stage)
        stage("restored-fingerprint")
        restored_tables = client.metadata(target)
        restored_defaults = client.schema_defaults(target)
        restored = client.fingerprint(target, restored_tables)
        report["restored"] = {**restored.summary(), **restored_defaults.summary()}
        stage("source-after-fingerprint")
        after_tables = client.metadata(SOURCE_DATABASE)
        after_defaults = client.schema_defaults(SOURCE_DATABASE)
        after = client.fingerprint(SOURCE_DATABASE, after_tables)
        report["sourceAfter"] = {**after.summary(), **after_defaults.summary()}
        if source_tables != after_tables or before != after or source_defaults != after_defaults:
            raise BackupError("SOURCE_CHANGED_DURING_DRILL")
        if source_defaults != restored_defaults:
            raise BackupError("RESTORE_SCHEMA_DEFAULTS_MISMATCH")
        if source_tables != restored_tables or before != restored:
            raise BackupError("RESTORE_FINGERPRINT_MISMATCH")
        report["status"] = "PASSED"
        stage("complete")
    except Exception as error:
        report["errorType"] = error.code if isinstance(error, BackupError) else type(error).__name__
        # Never report exception strings, CLI stderr, SQL, credentials, rows or keys.
    finally:
        report["timingsSeconds"][report["stage"]] = round(time.perf_counter() - clock, 6)
        report["completedAt"] = utc_now()
        if private is not None:
            try:
                if report_name:
                    private.write_new(report_name, canonical_json(report) + b"\n")
            except Exception as error:
                report["status"] = "FAILED"
                report["reportWriteErrorType"] = error.code if isinstance(error, BackupError) else type(error).__name__
            finally:
                private.__exit__(None, None, None)
    return report


if __name__ == "__main__":
    result = run_release_drill()
    print(json.dumps(result, ensure_ascii=False, indent=2))
    sys.exit(0 if result["status"] == "PASSED" else 1)
