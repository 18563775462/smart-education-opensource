"""Private file secrets shared by HTTP and background processes."""

import os
from pathlib import Path
import stat


def read_private_secret(filename):
    path = Path(filename)
    if not path.is_absolute():
        raise RuntimeError("服务密钥文件路径无效")
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW)
    with os.fdopen(fd, "rb") as stream:
        info = os.fstat(stream.fileno())
        if (
            not stat.S_ISREG(info.st_mode)
            or info.st_uid != os.getuid()
            or stat.S_IMODE(info.st_mode) & 0o077
            or not 1 <= info.st_size <= 8192
        ):
            raise RuntimeError("服务密钥文件权限无效")
        value = stream.read().decode("ascii").strip()
    if not value or "\n" in value or "\r" in value:
        raise RuntimeError("服务密钥文件内容无效")
    return value
