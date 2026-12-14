#!/usr/bin/env bash
# 构建 DaemonERP Maven 制品。可从任意目录调用。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

if ! command -v mvn >/dev/null 2>&1; then
  echo "[错误] 未找到 mvn，请安装 Maven 3.9+ 并确保在 PATH 中。" >&2
  exit 1
fi

cd "$ROOT"
echo "[DaemonERP] 构建目录: $ROOT"
exec mvn -B clean package "$@"
