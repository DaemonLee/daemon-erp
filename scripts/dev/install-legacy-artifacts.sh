#!/usr/bin/env bash
# 将原生工程构建产物与 bsmf.jar 安装到本地 Maven 仓库，供 daemon-erp-server 编译和运行使用。
# 这是 daemon-erp-server 的前置步骤；不会修改远程仓库或提交 Git。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
NATIVE_JAR="$ROOT/target/daemon-erp.jar"
BSMF_JAR="$ROOT/lib/bsmf.jar"

if [[ ! -f "$BSMF_JAR" ]]; then
  echo "[错误] 未找到 $BSMF_JAR" >&2
  exit 1
fi

cd "$ROOT"
echo "[DaemonERP] 构建原生制品..."
mvn -B -DskipTests package

if [[ ! -f "$NATIVE_JAR" ]]; then
  echo "[错误] 原生构建产物不存在: $NATIVE_JAR" >&2
  exit 1
fi

echo "[DaemonERP] 安装原生制品到本地 Maven 仓库（使用生成的空 POM，避免传递整棵原生依赖树）..."
mvn -B install:install-file \
  -Dfile="$NATIVE_JAR" \
  -DgroupId=com.daemon.erp \
  -DartifactId=daemon-erp \
  -Dversion=1.0.0-SNAPSHOT \
  -Dpackaging=jar \
  -DgeneratePom=true

echo "[DaemonERP] 安装 bsmf.jar 到本地 Maven 仓库..."
mvn -B install:install-file \
  -Dfile="$BSMF_JAR" \
  -DgroupId=com.blueseer.bsmf \
  -DartifactId=bsmf \
  -Dversion=1.0 \
  -Dpackaging=jar \
  -DgeneratePom=true

echo "[DaemonERP] 原生制品安装完成。现在可以构建 daemon-erp-server。"
