#!/usr/bin/env bash
#
# 构建可发布的 Android release 包，并归档还原崩溃栈所需的符号文件。
#
# 背景：
#   1. release 已开启 R8 混淆，一旦线上崩溃，没有 mapping.txt 就**永远**
#      无法还原 Java/Kotlin 栈。而 mapping.txt 位于 build/ 下，被 .gitignore
#      忽略，默认不会进入任何归档。
#   2. Dart 侧若开启 --obfuscate，还需要 --split-debug-info 产出的 symbols
#      才能还原 Dart 栈。
#   3. 本项目只发布 arm64，必须用 --target-platform 控制 ABI，
#      否则 APK 会混入残缺的其它 ABI 目录（能安装但启动崩溃）。
#
# 用法：
#   export EDUCATION_ANDROID_KEYSTORE_FILE=/path/to/release.jks
#   export EDUCATION_ANDROID_KEYSTORE_PASSWORD='...'
#   export EDUCATION_ANDROID_KEY_ALIAS='...'
#   export EDUCATION_ANDROID_KEY_PASSWORD='...'
#   export API_BASE_URL=https://your.domain/admin-api
#   ./scripts/build-release.sh 1.2.3
#
# 产物：
#   outputs/release/<version>/
#     ├── app-release.apk
#     ├── mapping.txt            # R8 混淆映射（Java/Kotlin 栈还原）
#     ├── symbols/               # Dart 混淆符号（Dart 栈还原）
#     └── BUILD_INFO.txt         # 版本、构建时间、commit、校验和

set -euo pipefail

VERSION="${1:-}"
if [[ -z "$VERSION" ]]; then
  printf '用法: %s <版本号，例如 1.2.3>\n' "$0" >&2
  exit 1
fi

APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="$APP_DIR/outputs/release/$VERSION"

required_vars=(
  EDUCATION_ANDROID_KEYSTORE_FILE
  EDUCATION_ANDROID_KEYSTORE_PASSWORD
  EDUCATION_ANDROID_KEY_ALIAS
  EDUCATION_ANDROID_KEY_PASSWORD
  API_BASE_URL
)
missing=()
for name in "${required_vars[@]}"; do
  [[ -z "${!name:-}" ]] && missing+=("$name")
done
if (( ${#missing[@]} > 0 )); then
  printf '缺少必需的环境变量：\n' >&2
  printf '  %s\n' "${missing[@]}" >&2
  exit 1
fi

cd "$APP_DIR"

# 只发布 arm64 真机包。--obfuscate 剥离 Dart 符号，--split-debug-info 保存
# 还原所需的符号表（两者必须成对使用，否则 Dart 栈不可读）。
printf '==> 构建 release APK（arm64 + R8 + Dart 混淆）\n'
flutter build apk --release \
  --target-platform=android-arm64 \
  --obfuscate \
  --split-debug-info=build/symbols \
  --dart-define=API_BASE_URL="$API_BASE_URL"

APK="build/app/outputs/flutter-apk/app-release.apk"
MAPPING="build/app/outputs/mapping/release/mapping.txt"

[[ -f "$APK" ]] || { printf '找不到 APK：%s\n' "$APK" >&2; exit 1; }
[[ -f "$MAPPING" ]] || { printf '找不到 mapping.txt：%s\n' "$MAPPING" >&2; exit 1; }

mkdir -p "$OUT_DIR"
cp "$APK" "$OUT_DIR/app-release.apk"
cp "$MAPPING" "$OUT_DIR/mapping.txt"
if [[ -d build/symbols ]]; then
  cp -R build/symbols "$OUT_DIR/symbols"
else
  printf '警告：未找到 Dart 符号目录 build/symbols\n' >&2
fi

{
  printf '版本: %s\n' "$VERSION"
  printf '构建时间: %s\n' "$(date '+%Y-%m-%d %H:%M:%S %z')"
  printf 'Git commit: %s\n' "$(git -C "$APP_DIR" rev-parse HEAD 2>/dev/null || echo unknown)"
  printf 'Git branch: %s\n' "$(git -C "$APP_DIR" rev-parse --abbrev-ref HEAD 2>/dev/null || echo unknown)"
  printf 'Flutter: %s\n' "$(flutter --version 2>/dev/null | head -1)"
  printf 'API_BASE_URL: %s\n' "$API_BASE_URL"
  printf 'APK 大小: %s\n' "$(du -h "$OUT_DIR/app-release.apk" | cut -f1)"
  printf 'APK SHA-256: %s\n' "$(shasum -a 256 "$OUT_DIR/app-release.apk" | cut -d' ' -f1)"
} > "$OUT_DIR/BUILD_INFO.txt"

printf '\n==> 归档完成：%s\n' "$OUT_DIR"
ls -lh "$OUT_DIR"

printf '\n重要：mapping.txt 与 symbols/ 是还原崩溃栈的唯一凭据，\n'
printf '请随每个版本长期保存；缺失后该版本的线上崩溃将无法定位。\n'
