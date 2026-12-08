"""固定公开revision的大小/哈希检查，运行期不联网，也不加载pickle或远程代码。"""
import hashlib
import json
from pathlib import Path


def verify_snapshot(directory: Path, manifest: dict | None = None) -> str:
    if manifest is None:
        manifest = json.loads((Path(__file__).resolve().parents[1] / "model-manifest.json").read_text())
    for item in manifest["files"]:
        name = item["name"]
        if Path(name).name != name:
            raise RuntimeError("Invalid model manifest")
        path = directory / name
        if path.is_symlink() or not path.is_file() or path.stat().st_size != item["size"]:
            raise RuntimeError("Local model snapshot is incomplete or changed")
        if "sha256" in item:
            digest = hashlib.sha256()
            expected = item["sha256"]
        else:
            digest = hashlib.sha1()
            digest.update(f"blob {item['size']}\0".encode())
            expected = item["gitBlobSha1"]
        with path.open("rb") as source:
            while chunk := source.read(1024 * 1024):
                digest.update(chunk)
        if digest.hexdigest() != expected:
            raise RuntimeError("Local model snapshot hash verification failed")
    return manifest["revision"]
