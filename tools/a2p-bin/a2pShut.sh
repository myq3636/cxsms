#!/bin/bash

set -u

A2P_HOME="${A2P_HOME:-/usr/local/a2p}"
# the cluster's modules; the 10th column (host) says which run on this machine (docs/共享conf按机器启动模块设计.md)
MODULE_CONF="${A2P_MODULE_CONF:-$A2P_HOME/conf/a2p_modules.conf}"
ANY_HOST=false
RUN_DIR="${A2P_RUN_DIR:-$A2P_HOME/run}"
MAIN_CLASS="com.king.gmms.GmmsLauncher"
TIMEOUT=30
FORCE=false
TARGETS=()

usage() {
    cat <<EOF
Usage: $0 [--config FILE] [--timeout SECONDS] [--force] [--any-host] [module|role ...]

Stops the modules of this machine: the host column of conf/a2p_modules.conf.
  --force     kill -9 at once
  --any-host  stop a module named on the command line although it runs on another machine

Examples:
  $0
  $0 smpp-server
  $0 MultiSmppServer2
  $0 --force CoreEngine3
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --config)
            shift
            MODULE_CONF="${1:-}"
            ;;
        --timeout)
            shift
            TIMEOUT="${1:-30}"
            ;;
        --force|kill)
            FORCE=true
            ;;
        --any-host)
            ANY_HOST=true
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            TARGETS+=("$1")
            ;;
    esac
    shift
done

if [ ! -f "$MODULE_CONF" ]; then
    echo "Module config not found: $MODULE_CONF"
    exit 1
fi

export A2P_HOME

pid_file() {
    echo "$RUN_DIR/$1.pid"
}

find_module_pids() {
    local module="$1"
    local pids=""
    local pf
    pf="$(pid_file "$module")"
    if [ -f "$pf" ]; then
        local pid
        pid="$(cat "$pf" 2>/dev/null)"
        if [ -n "$pid" ] && kill -0 "$pid" >/dev/null 2>&1; then
            pids="$pid"
        fi
    fi
    local found
    found="$(ps -ef \
        | grep java \
        | grep -F -- "-Da2p_home=$A2P_HOME" \
        | grep -F -- "-Dmodule=$module" \
        | grep -F -- "$MAIN_CLASS" \
        | grep -v grep \
        | awk '{print $2}' \
        | grep -v "^$$$")"
    if [ -n "$found" ]; then
        pids="$pids $found"
    fi
    echo "$pids" | tr ' ' '\n' | awk 'NF && !seen[$0]++'
}

is_selected() {
    local module="$1"
    local role="$2"
    if [ "${#TARGETS[@]}" -eq 0 ]; then
        return 0
    fi
    local target
    for target in "${TARGETS[@]}"; do
        if [ "$target" = "$module" ] || [ "$target" = "$role" ]; then
            return 0
        fi
    done
    return 1
}

run_custom_stop() {
    local module="$1"
    local stop_cmd="$2"
    if [ -z "$stop_cmd" ]; then
        return 1
    fi
    echo "Stopping custom module $module: $stop_cmd"
    sh -c "$stop_cmd"
    rm -f "$(pid_file "$module")"
}

wait_for_exit() {
    local pid="$1"
    local waited=0
    while kill -0 "$pid" >/dev/null 2>&1; do
        if [ "$waited" -ge "$TIMEOUT" ]; then
            return 1
        fi
        sleep 1
        waited=$((waited + 1))
    done
    return 0
}

stop_java_module() {
    local module="$1"
    local pids
    pids="$(find_module_pids "$module")"
    if [ -z "$pids" ]; then
        echo "Module $module is not running."
        rm -f "$(pid_file "$module")"
        return 0
    fi

    if [ "$FORCE" = true ]; then
        echo "Force killing module $module: $pids"
        kill -9 $pids >/dev/null 2>&1
        rm -f "$(pid_file "$module")"
        return 0
    fi

    echo "Stopping module $module: $pids"
    kill $pids >/dev/null 2>&1
    local alive=""
    local pid
    for pid in $pids; do
        if ! wait_for_exit "$pid"; then
            alive="$alive $pid"
        fi
    done
    if [ -n "$alive" ]; then
        echo "Force killing module $module after timeout:${alive}"
        kill -9 $alive >/dev/null 2>&1
    fi
    rm -f "$(pid_file "$module")"
}

stop_line() {
    local line="$1"
    local enabled module role class_name node_id profile order start_cmd stop_cmd
    local host
    IFS='|' read -r enabled module role class_name node_id profile order start_cmd stop_cmd host <<EOF
$line
EOF
    [ "$enabled" = "1" ] || return 0
    is_selected "$module" "$role" || return 0
    if [ -n "${stop_cmd:-}" ]; then
        run_custom_stop "$module" "$stop_cmd"
    else
        stop_java_module "$module"
    fi
}

# the lines of this machine (the host column, docs/共享conf按机器启动模块设计.md)
. "$(cd "$(dirname "$0")" && pwd)/a2p_hosts.sh"
A2P_MULTI_HOST=false
if a2p_is_multi_host "$MODULE_CONF"; then
    A2P_MULTI_HOST=true
fi
a2p_warn_host_conf
SELECTED=()
REFUSED=0
OTHERS=""
named() {
    local t
    for t in "${TARGETS[@]}"; do
        [ "$t" = "$1" ] && return 0
    done
    return 1
}
while IFS= read -r line; do
    case "$line" in
        ''|\#*) continue ;;
    esac
    enabled="$(echo "$line" | awk -F'|' '{print $1}')"
    module="$(echo "$line" | awk -F'|' '{print $2}')"
    role="$(echo "$line" | awk -F'|' '{print $3}')"
    [ "$enabled" = "1" ] || continue
    is_selected "$module" "$role" || continue
    case "$(a2p_where "$line")" in
        here)
            SELECTED+=("$line")
            ;;
        other)
            if [ "${#TARGETS[@]}" -gt 0 ] && named "$module"; then
                if [ "$ANY_HOST" = true ]; then
                    echo "WARN: $module runs on $(a2p_host_of "$line"), stopped on this machine (--any-host)"
                    SELECTED+=("$line")
                else
                    echo "$module runs on $(a2p_host_of "$line"), not on this machine ($A2P_HOST_IDS); --any-host to stop it here"
                    REFUSED=1
                fi
            else
                OTHERS="$OTHERS $module($(a2p_host_of "$line"))"
            fi
            ;;
        nohost)
            echo "$module has no host in $MODULE_CONF (some lines have one): not stopped on any machine"
            ;;
        bad)
            echo "$module: one host in the 10th column, not \"$(a2p_host_of "$line")\": not stopped"
            REFUSED=1
            ;;
    esac
done < "$MODULE_CONF"
if [ "${#SELECTED[@]}" -eq 0 ]; then
    echo "No module of this machine matched targets: ${TARGETS[*]:-all}"
    exit 1
fi

for ((idx=${#SELECTED[@]}-1; idx>=0; idx--)); do
    stop_line "${SELECTED[$idx]}"
done

[ "$REFUSED" -eq 0 ] || exit 1
