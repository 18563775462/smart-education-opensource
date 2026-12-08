#!/usr/bin/env bash
#
# 从环境变量生成 HarmonyOS 签名配置，写入 build-profile.json5。
#
# 背景：build-profile.json5 会提交进版本库，因此不得包含真实凭据。
# 本脚本在本地构建或 CI 中把环境变量注入到该文件的签名段，
# 避免密码以明文形式进入 Git 历史。
#
# 用法：
#   export HOS_KEYSTORE_FILE=/path/to/app.p12
#   export HOS_KEYSTORE_PASSWORD='...'
#   export HOS_KEY_ALIAS=my-alias
#   export HOS_KEY_PASSWORD='...'
#   export HOS_CERT_PATH=/path/to/app-chain.cer
#   export HOS_PROFILE_PATH=/path/to/education.p7b
#   ./scripts/gen-signing.sh
#
# 该脚本只在本机/CI 临时生效；提交前请确认 build-profile.json5 中
# 的凭据字段仍为空字符串。

set -euo pipefail

OHOS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET="$OHOS_DIR/build-profile.json5"

required_vars=(
  HOS_KEYSTORE_FILE
  HOS_KEYSTORE_PASSWORD
  HOS_KEY_ALIAS
  HOS_KEY_PASSWORD
  HOS_CERT_PATH
  HOS_PROFILE_PATH
)

missing=()
for name in "${required_vars[@]}"; do
  if [[ -z "${!name:-}" ]]; then
    missing+=("$name")
  fi
done

if (( ${#missing[@]} > 0 )); then
  printf '缺少必需的环境变量：\n' >&2
  printf '  %s\n' "${missing[@]}" >&2
  printf '\n参考本脚本头部注释设置后再运行。\n' >&2
  exit 1
fi

if [[ ! -f "$TARGET" ]]; then
  printf '找不到 %s\n' "$TARGET" >&2
  exit 1
fi

# 用 Python 做结构化替换，避免 sed 处理 JSON 的转义问题。
python3 - "$TARGET" <<'PY'
import json
import os
import re
import sys

path = sys.argv[1]
raw = open(path, encoding="utf-8").read()

# 去掉 // 行注释以便解析（本文件只用行注释）。
stripped = re.sub(r'^\s*//.*$', '', raw, flags=re.MULTILINE)
data = json.loads(stripped)

material = data["app"]["signingConfigs"][0]["material"]
material["storeFile"] = os.environ["HOS_KEYSTORE_FILE"]
material["storePassword"] = os.environ["HOS_KEYSTORE_PASSWORD"]
material["keyAlias"] = os.environ["HOS_KEY_ALIAS"]
material["keyPassword"] = os.environ["HOS_KEY_PASSWORD"]
material["certpath"] = os.environ["HOS_CERT_PATH"]
material["profile"] = os.environ["HOS_PROFILE_PATH"]

with open(path, "w", encoding="utf-8") as handle:
    json.dump(data, handle, ensure_ascii=False, indent=2)
    handle.write("\n")
PY

printf '已写入签名配置：%s\n' "$TARGET"
printf '提示：提交前请还原凭据字段为空，避免再次泄露。\n'
