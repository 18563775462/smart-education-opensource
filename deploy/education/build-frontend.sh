#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
bash "$repo_root/deploy/education/apply-admin-list-layout.sh"
whiteboard_patch="$repo_root/deploy/education/whiteboard-ocr.patch"
review_patch="$repo_root/deploy/education/whiteboard-ocr-review.patch"
source_patch="$repo_root/deploy/education/whiteboard-ocr-source.patch"
if ! git -C "$repo_root" apply --reverse --check "$source_patch" 2>/dev/null; then
  if ! git -C "$repo_root" apply --reverse --check "$review_patch" 2>/dev/null; then
    # Newer vendor trees already contain the OCR workflow with a different theme.
    if ! git -C "$repo_root" apply --check "$review_patch" 2>/dev/null &&
       ! git -C "$repo_root" apply --reverse --check "$whiteboard_patch" 2>/dev/null; then
      git -C "$repo_root" apply --whitespace=error "$whiteboard_patch"
    fi
    git -C "$repo_root" apply --whitespace=error "$review_patch"
  fi
  git -C "$repo_root" apply --whitespace=error "$source_patch"
fi
symbols_patch="$repo_root/deploy/education/whiteboard-ocr-symbols.patch"
if ! git -C "$repo_root" apply --reverse --check "$symbols_patch" 2>/dev/null; then
  git -C "$repo_root" apply --whitespace=error "$symbols_patch"
fi
teacher_navigation_patch="$repo_root/deploy/education/teacher-navigation.patch"
if ! git -C "$repo_root" apply --reverse --check "$teacher_navigation_patch" 2>/dev/null; then
  git -C "$repo_root" apply --whitespace=error "$teacher_navigation_patch"
fi
node "$repo_root/deploy/education/apply-whiteboard-video.mjs"
node "$repo_root/deploy/education/apply-whiteboard-chat.mjs"
cd "$repo_root/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele"
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=6144}"
export VITE_GLOB_API_URL=/admin-api VITE_AGENT_V2_API_URL=/agent-v2-api
# 站点唯一的 HTTPS 入口。VITE_BASE_URL 供 WebSocket、Druid、Knife4j 等需要
# 绝对地址的地方使用；留空会让 ws 地址退化成 `//infra/ws` 而连不上。
export VITE_BASE_URL="${EDU_PUBLIC_ORIGIN:-https://edu.example.com}"
export VITE_APP_API_ENCRYPT_ENABLE=false
export VITE_APP_API_ENCRYPT_REQUEST_KEY='' VITE_APP_API_ENCRYPT_RESPONSE_KEY=''
pnpm build
cd "$repo_root"
node deploy/education/prepare-frontend.mjs
# Vite 在构建阶段生成的 dist.zip 早于运行时配置归一化，直接发布会带入本地后端地址。
# 归一化完成后重新打包，确保上传产物与校验目标一致。
cd "$repo_root/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele"
rm -f dist.zip
(cd dist && zip -qr ../dist.zip .)
