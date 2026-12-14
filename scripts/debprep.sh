#!/bin/bash

# 历史发行脚本（源自上游 BlueSeer Debian 打包流程）。
# 其中 /home/vcs 为原作者构建机绝对路径，本阶段未适配，也不属于 DaemonERP 的开发/发布流程。
# 当前支持的构建与启动方式见 scripts/dev/ 与 docs/engineering-baseline.md。

# script to create directory structure for deb packaging

bs="daemon-erp.sqlite.linux.v1.0.0"
bsshare="$bs/usr/share/daemon-erp"
rm -fR daemon-erp.sqlite.linux.v1.0.0
rm -f daemon-erp.sqlite.linux.v1.0.0.deb
cp -R ../sf/linux/daemon-erp.sqlite.linux.v1.0.0 $bs
mkdir $bs/usr
mkdir $bs/usr/share
mkdir $bs/usr/share/daemon-erp
mkdir $bs/usr/bin

echo "creating DaemonERP config file...."
echo "DBTYPE=sqlite" >$bsshare/bs.cfg
echo "DB=data/en/bsdb.db" >>$bsshare/bs.cfg
echo "USER=bs_user" >>$bsshare/bs.cfg
echo "PASS=bspasswd" >>$bsshare/bs.cfg
echo "IP=localhost" >>$bsshare/bs.cfg
echo "PORT=3306" >>$bsshare/bs.cfg
echo "DRIVER=org.sqlite.JDBC" >>$bsshare/bs.cfg
echo "LANGUAGE=en" >>$bsshare/bs.cfg
echo "COUNTRY=US" >>$bsshare/bs.cfg

cp bslogging.properties $bsshare/
cp ../.patch $bsshare/
cp -R ../dist $bsshare/
cp -R ../sf/data $bsshare/
cp -R ../sf/zebra $bsshare/
cp -R ../sf/edi $bsshare/
cp -R ../sf/temp $bsshare/
cp -R ../sf/logs $bsshare/
cp -R ../sf/attachments $bsshare/
cp -R ../sf/conf $bsshare/
cp -R ../sf/custom $bsshare/
cp -R ../sf/patches $bsshare/
cp -R ../sf/jasper $bsshare/
cp -R ../sf/images $bsshare/
jredir="${DAEMON_ERP_JRE:-../jre26}"
if [[ -d "$jredir" ]]; then
  cp -R "$jredir" $bsshare/
else
  echo "Warning: $jredir not found; skipping JRE bundle." >&2
fi

rm -f $bs/usr/bin/daemon-erp
echo "cd /usr/share/daemon-erp; jre26/bin/java -D\"java.util.logging.config.file=bslogging.properties\" -cp \".:custom/*:dist/*:edi/maps/*\" bsmf.MainFrame" >>$bs/usr/bin/daemon-erp

chmod -R 0755 $bs
chmod -R 0777 $bsshare/data
chmod -R 0777 $bsshare/zebra
chmod -R 0777 $bsshare/edi
chmod -R 0777 $bsshare/temp
chmod -R 0777 $bsshare/logs
chmod -R 0777 $bsshare/attachments
chmod -R 0777 $bsshare/conf
chmod -R 0777 $bsshare/custom
chmod -R 0777 $bsshare/patches
chmod -R 0777 $bsshare/jasper
chmod -R 0777 $bsshare/images
chmod -R 0777 $bsshare/data/en/bsdb.db


#echo -n "Enter the administrator password for the MySQL Database: "
#read PASS


dpkg -b $bs

echo "you're done"
