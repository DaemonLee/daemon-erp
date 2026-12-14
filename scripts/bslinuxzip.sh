#!/bin/bash

# 历史发行脚本（源自上游 BlueSeer 打包流程）。
# 其中 /home/vcs 为原作者构建机绝对路径，本阶段未适配，也不属于 DaemonERP 的开发/发布流程。
# 当前支持的构建与启动方式见 scripts/dev/ 与 docs/engineering-baseline.md。


if (( $# == 0 )); then
    echo "Warning: No parameters provided." >&2
    echo "Usage: $0 must pass patch number as first parameter" >&2
    exit 1
fi

jaronly="daemon-erp.jaronly.1.0.0.$1.zip"
## creation of generic zip for both sqlite and mysql versions
bsdir=$(pwd)
bszip="daemon-erp.generic.linux.v1.0.0.zip"
rm -f $bszip
cd ../sf
zip ../scripts/$bszip jasper/*
zip -u ../scripts/$bszip zebra/*
zip -u ../scripts/$bszip patches/*
zip -u ../scripts/$bszip temp/*
zip -u ../scripts/$bszip logs/*
zip -u ../scripts/$bszip attachments/*
zip -u ../scripts/$bszip conf/*
zip -u ../scripts/$bszip custom/*
zip -r ../scripts/$bszip data/*
zip -r ../scripts/$bszip edi/*
zip -u ../scripts/$bszip images/*
cd ../scripts
cp bs.cfg.sqlite.linux bs.cfg
zip -u $bszip ../dist/*
zip -u $bszip bs.cfg
zip -u $bszip bs.cfg.sqlite
zip -u $bszip bs.cfg.mysql
zip -u $bszip bslogging.properties
zip -u $bszip .patch
zip -u $bszip login.sh
zip -u $bszip mysql_install.sh
zip -u $bszip langconvert.sh
zip -u $bszip controlM.sh
zip -u $bszip bsapi.service
zip -u $bszip bsapi.service.sh

distdir="${DAEMON_ERP_DIST:-$bsdir/../test/dist}"
jredir="${DAEMON_ERP_JRE:-$bsdir/../jre26}"
zip -j $jaronly "$distdir/daemon-erp.jar" "$distdir/bsmf.jar"

if [[ -d "$jredir" ]]; then
  ( cd "$(dirname "$jredir")" && zip -ru "$bsdir/$bszip" "$(basename "$jredir")"/* )
else
  echo "Warning: $jredir not found; skipping JRE bundle." >&2
fi

