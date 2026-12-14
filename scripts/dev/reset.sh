#!/usr/bin/env bash
# 备份并重置开发实例。默认要求交互确认；非交互环境必须追加 --yes。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

JAR="$ROOT/target/daemon-erp.jar"
if [[ ! -f "$JAR" ]]; then
  echo "[错误] 未找到 $JAR，请先执行 scripts/dev/build.sh。" >&2
  exit 2
fi

INSTANCE="${DAEMON_ERP_INSTANCE:-$ROOT/dev/instance}"

ARGS=("$@")
HAS_INSTANCE=0
for arg in ${ARGS[@]+"${ARGS[@]}"}; do
  [[ "$arg" == "--instance" ]] && HAS_INSTANCE=1
done
(( HAS_INSTANCE )) || ARGS+=(--instance "$INSTANCE")

cd "$ROOT"
exec java -Ddaemon.erp.root="$ROOT" \
  -cp "$JAR:$ROOT/target/lib/*" \
  com.daemon.erp.dev.DevInstanceManager reset "${ARGS[@]}"
