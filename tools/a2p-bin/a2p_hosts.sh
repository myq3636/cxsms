# Sourced by a2pStart.sh and a2pShut.sh: which modules of conf/a2p_modules.conf run on this machine
# (docs/共享conf按机器启动模块设计.md). The 10th column "host" names the machine of a module: an IPv4 address
# of this machine (the private one, as on its network interfaces), its host name, or the alias A2P_HOST_ALIAS
# of bin/a2p_host.env. A file in which no enabled line has a host is a single-machine file: every module runs here.

# the names of this machine: host names, every IPv4 address, the alias
a2p_host_ids() {
    local ids alias
    ids="$(hostname 2>/dev/null) $(hostname -s 2>/dev/null) $(hostname -I 2>/dev/null)"
    ids="$ids $(ip -o -4 addr show 2>/dev/null | awk '{split($4, a, "/"); print a[1]}')"
    if [ -f "$A2P_HOME/bin/a2p_host.env" ]; then
        alias="$(grep -m1 '^A2P_HOST_ALIAS=' "$A2P_HOME/bin/a2p_host.env" | cut -d= -f2- | tr -d '\r" ')"
        [ -n "$alias" ] && ids="$ids $alias"
    fi
    # each once; IPv6 and the loopback left out
    echo $ids | tr ' ' '\n' | awk 'NF && $0 !~ /:/ && $0 != "127.0.0.1" && !seen[$0]++' | tr '\n' ' ' | sed 's/ $//'
}

# true when some enabled line of the file names its host
a2p_is_multi_host() {
    awk -F'|' '!/^[[:space:]]*(#|$)/ && $1 == "1" && $10 ~ /[^[:space:]]/ { found = 1 } END { exit found ? 0 : 1 }' "$1"
}

# the host column of a line (spaces removed)
a2p_host_of() {
    echo "$1" | awk -F'|' '{print $10}' | tr -d ' \r\t'
}

# where the module of a line runs: here, other (another machine), nohost (multi-host file, no host: nowhere),
# bad (more than one host written)
a2p_where() {
    local host id
    host="$(a2p_host_of "$1")"
    if [ -z "$host" ]; then
        if [ "$A2P_MULTI_HOST" = true ]; then echo nohost; else echo here; fi
        return
    fi
    case "$host" in
        *,*|*\;*) echo bad; return ;;
    esac
    for id in $A2P_HOST_IDS; do
        if [ "$id" = "$host" ]; then
            echo here
            return
        fi
    done
    echo other
}

# the old per-machine file is not used any more
a2p_warn_host_conf() {
    if [ -f "$A2P_HOME/bin/a2p_modules.host.conf" ]; then
        echo "WARN: bin/a2p_modules.host.conf is not used any more, the host column of conf/a2p_modules.conf decides"
    fi
}

A2P_HOST_IDS="$(a2p_host_ids)"
