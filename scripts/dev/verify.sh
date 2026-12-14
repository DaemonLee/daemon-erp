#!/usr/bin/env bash
# 校验开发实例：SQLite 完整性、用户/菜单/权限/组织等基础数据。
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
  com.daemon.erp.dev.DevInstanceManager verify "${ARGS[@]}"
