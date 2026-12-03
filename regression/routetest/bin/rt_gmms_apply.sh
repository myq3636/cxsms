#!/bin/bash
# The GmmsConfig lines of a case on another machine (docs/路由服务器测试说明.md 5.1): Gmms/ is not shared, so run_case.sh
# (and rt.RouteCase for phase2/gmms.append) puts the lines it appends into the shared conf/gmmsconfig/run_case.append;
# this script, run on the other machine, appends them to its own Gmms/GmmsConfig.properties and puts it back after.
#   rt_gmms_apply.sh watch     (in the background before the case) every second: apply when run_case.append is new or
#                              changed, put back when it is gone; stops on SIGTERM / the file .../run_case.watch.stop
#   rt_gmms_apply.sh apply     once
#   rt_gmms_apply.sh restore   once
# After applying it writes conf/gmmsconfig/run_case.applied.{ServerIP} = the md5 of run_case.append (run_case.sh and
# rt.RouteCase wait for it when RT_PEERS lists this machine's ServerIP); it removes it after putting the file back.
set -u
A2P=${A2P_HOME:-/usr/local/a2p}
G="$A2P/Gmms/GmmsConfig.properties"
SAVE="$G.rtsave"
SHARE="$A2P/conf/gmmsconfig"
APPEND="$SHARE/run_case.append"

server_ip() {
	local f="$G"
	[ -f "$SAVE" ] && f="$SAVE"
	grep -m1 '^ServerIP[[:space:]]*=' "$f" | cut -d= -f2- | tr -d ' \r\t'
}
ACK="$SHARE/run_case.applied.$(server_ip)"

apply() {
	local sum tmp
	# run_case.sh may remove the file at any moment (the case ended): work on a copy; gone: nothing to do now
	tmp=$(mktemp) || return 0
	if ! cp "$APPEND" "$tmp" 2>/dev/null; then rm -f "$tmp"; return 0; fi
	sum=$(md5sum < "$tmp" | cut -d' ' -f1)
	if [ -f "$ACK" ] && [ -f "$SAVE" ] && [ "$(cat "$ACK")" = "$sum" ]; then rm -f "$tmp"; return 0; fi
	[ -f "$SAVE" ] || cp -p "$G" "$SAVE"
	{ cat "$SAVE"; echo; cat "$tmp"; } > "$G"
	echo "$sum" > "$ACK"
	echo "[$(date '+%F %T')] applied $(grep -cv '^[[:space:]]*\(#\|$\)' "$tmp") line(s) of $APPEND to $G"
	rm -f "$tmp"
}

restore() {
	[ -f "$SAVE" ] || { rm -f "$ACK"; return 0; }
	cat "$SAVE" > "$G" && rm -f "$SAVE" "$ACK"
	echo "[$(date '+%F %T')] $G put back"
}

case "${1:-}" in
apply)
	[ -f "$APPEND" ] || { echo "No $APPEND"; exit 1; }
	apply
	;;
restore)
	restore
	;;
watch)
	rm -f "$SHARE/run_case.watch.stop"
	trap 'restore; exit 0' TERM INT
	echo "[$(date '+%F %T')] watching $APPEND for $G"
	until [ -f "$SHARE/run_case.watch.stop" ]; do
		if [ -f "$APPEND" ]; then apply; else restore; fi
		sleep 1
	done
	rm -f "$SHARE/run_case.watch.stop"
	restore
	;;
*)
	echo "Usage: $0 watch | apply | restore"
	exit 2
	;;
esac
