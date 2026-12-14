#!/usr/bin/env bash
# 从开发实例目录启动原生 Swing 程序。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
INSTANCE="${DAEMON_ERP_INSTANCE:-$ROOT/dev/instance}"
JAR="$ROOT/target/daemon-erp.jar"

if [[ ! -f "$JAR" ]]; then
  echo "[错误] 未找到 $JAR，请先执行 scripts/dev/build.sh。" >&2
  exit 2
fi
if [[ ! -f "$INSTANCE/bs.cfg" ]]; then
  echo "[错误] 实例目录缺少 bs.cfg: $INSTANCE" >&2
  echo "       请先执行 scripts/dev/init.sh 创建开发实例。" >&2
  exit 2
fi
if ! command -v java >/dev/null 2>&1; then
  echo "[错误] 未找到 java，请安装 JDK 21 并确保在 PATH 中。" >&2
  exit 1
fi

JAVA_OPTS=(
  -Djava.awt.headless=false
  -Djava.util.logging.config.file=bslogging.properties
  -Ddaemon.erp.root="$ROOT"
  -Ddaemon.erp.instance="$INSTANCE"
)
if [[ "$(uname -s)" == "Darwin" ]]; then
  JAVA_OPTS+=(-Xdock:name=DaemonERP)
fi

cd "$INSTANCE"
echo "[DaemonERP] 工作目录: $INSTANCE"
exec java "${JAVA_OPTS[@]}" \
  -cp "$JAR:$ROOT/target/lib/*" \
  com.daemon.erp.dev.DaemonErpLauncher "$@"
