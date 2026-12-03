#!/bin/bash

##################################################################################
#
#               a2pctl: the module registry, modules added and removed without stopping
#               (docs/不停机增减模块和Redis操作手册.md 1.2)
#
#   a2pctl.sh init [--from-file] | status
#   a2pctl.sh add NAME --node-id N [--shards S] [--dry-run] [--force]
#   a2pctl.sh remove NAME [--shards-to OTHER] [--dry-run] [--force]
#   a2pctl.sh resume [--force] | cancel [NAME] | drain NAME [--wait]
#   a2pctl.sh drain-dr NAME [--dry-run] [--force] | metrics [NAME] [--json]
#
#   For modules running with ModuleRegistryEnable=true (manual 1.3; the tool does not check it, so do not
#   add or remove with the registry off). Runs on any machine: it reads this machine's GmmsConfig
#   (same on every machine but ServerIP and NodeID: a2pGmmsConfig.sh check) and the shared conf. One operation
#   at a time (Redis lock system:modules:lock).
#
##################################################################################
a2p_home=${A2P_HOME:-/usr/local/a2p}
a2p_libpath=$a2p_home/Gmms/WEB-INF/lib
runableclass=com.king.gmms.ha.A2pCtl

if [ ! -f "$a2p_home/Gmms/GmmsConfig.properties" ] ; then
        echo "No $a2p_home/Gmms/GmmsConfig.properties (A2P_HOME=$a2p_home)"
        exit 1
fi
# what it logs goes to log/A2pCtl.log (log4j2.xml, module A2pCtl); the result is printed
exec java -Xmx256m -Da2p_home=$a2p_home/ -Dlog4j.configurationFile=$a2p_home/conf/log4j2.xml \
        -cp "$a2p_libpath/*" $runableclass "$@"
