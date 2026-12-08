#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
layout_patch="$script_dir/admin-list-layout.patch"

if [[ ! -f "$repo_root/yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/package.json" ]]; then
  echo "Install the complete Vben source distribution before applying the admin list layout." >&2
  exit 1
fi

# The main repository ignores most of the vendor workspace. Apply the saved UI
# changes to a fresh copy, or leave an already patched copy as it is.
if git -C "$repo_root" apply --reverse --check "$layout_patch" 2>/dev/null; then
  exit 0
fi

if ! git -C "$repo_root" apply --check --whitespace=error "$layout_patch"; then
  echo "The admin list layout patch does not match this Vben checkout. Check the vendor version and local changes first." >&2
  exit 1
fi

git -C "$repo_root" apply --whitespace=error "$layout_patch"
