#!/usr/bin/env bash
# 首次创建安全开发实例。不会覆盖已有实例。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"

JAR="$ROOT/target/daemon-erp.jar"
if [[ ! -f "$JAR" ]]; then
  echo "[DaemonERP] 未找到 $JAR，先执行构建..."
  "$SCRIPT_DIR/build.sh" -DskipTests
fi

INSTANCE="${DAEMON_ERP_INSTANCE:-$ROOT/dev/instance}"
LANG_CODE="${DAEMON_ERP_LANG:-en}"

ARGS=("$@")
HAS_LANG=0
HAS_INSTANCE=0
for arg in ${ARGS[@]+"${ARGS[@]}"}; do
  [[ "$arg" == "--lang" ]] && HAS_LANG=1
  [[ "$arg" == "--instance" ]] && HAS_INSTANCE=1
done
(( HAS_LANG )) || ARGS+=(--lang "$LANG_CODE")
(( HAS_INSTANCE )) || ARGS+=(--instance "$INSTANCE")

cd "$ROOT"
exec java -Ddaemon.erp.root="$ROOT" \
  -cp "$JAR:$ROOT/target/lib/*" \
  com.daemon.erp.dev.DevInstanceManager init "${ARGS[@]}"
