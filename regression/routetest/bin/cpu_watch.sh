#!/bin/bash
# %CPU of the a2p modules and Redis on a machine without the test tool (docs/性能测试部署与执行手册.md 10): the .cpu
# line of bin/perf_watch.sh, every PERF_WATCH_SEC (default 10) seconds until OUT_PREFIX.stop exists.
#   cpu_watch.sh OUT_PREFIX
OUT=$1
rm -f "$OUT.stop"
while [ ! -f "$OUT.stop" ]; do
	t=$(date +%s)
	echo "$t $(top -b -n2 -d1 -c -w 512 | awk '/^top -/{n++} n==2 && /^%Cpu/ {idle=$8} n==2 && /-Dmodule=|redis-server|mysqld/ {c=$9; m="mysqld"; if (match($0,/-Dmodule=[A-Za-z0-9]+/)) m=substr($0,RSTART+9,RLENGTH-9); else if (match($0,/:[0-9][0-9][0-9][0-9]+( |$)/)) m="redis" substr($0,RSTART,RLENGTH); gsub(/ /,"",m); printf "%s=%s ", m, c} END {printf "idle=%s", idle}')" >> "$OUT.cpu"
	sleep $(( ${PERF_WATCH_SEC:-10} - 2 ))
done
