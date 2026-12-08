import hashlib

import pytest

from reranker_service.snapshot import verify_snapshot


def test_snapshot_accepts_only_exact_fixed_content(tmp_path):
    content = b"safe model test"
    path = tmp_path / "model.safetensors"
    path.write_bytes(content)
    manifest = {"revision":"test-revision", "files":[{
        "name":path.name, "size":len(content), "sha256":hashlib.sha256(content).hexdigest(),
    }]}
    assert verify_snapshot(tmp_path, manifest) == "test-revision"
    path.write_bytes(b"x" * len(content))
    with pytest.raises(RuntimeError, match="hash"):
        verify_snapshot(tmp_path, manifest)
    path.unlink()
    with pytest.raises(RuntimeError, match="incomplete"):
        verify_snapshot(tmp_path, manifest)


def test_git_blob_hash_and_unsafe_manifest_path(tmp_path):
    content = b"{}"
    (tmp_path / "config.json").write_bytes(content)
    expected = hashlib.sha1(b"blob 2\0" + content).hexdigest()
    manifest = {"revision":"test", "files":[{"name":"config.json", "size":2, "gitBlobSha1":expected}]}
    assert verify_snapshot(tmp_path, manifest) == "test"
    manifest["files"][0]["name"] = "../config.json"
    with pytest.raises(RuntimeError, match="manifest"):
        verify_snapshot(tmp_path, manifest)
