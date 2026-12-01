#!/bin/bash

set -u

A2P_HOME="${A2P_HOME:-/usr/local/a2p}"
JAVA_BIN="${JAVA_BIN:-${JAVA_HOME:+$JAVA_HOME/bin/}java}"
# the cluster's modules; the 10th column (host) says which run on this machine (docs/共享conf按机器启动模块设计.md)
MODULE_CONF="${A2P_MODULE_CONF:-$A2P_HOME/conf/a2p_modules.conf}"
ANY_HOST=false
RUN_DIR="${A2P_RUN_DIR:-$A2P_HOME/run}"
LOG_DIR="${A2P_LOG_DIR:-$A2P_HOME/bin}"
GC_LOG_DIR="${A2P_GC_LOG_DIR:-$A2P_HOME/log}"
MAIN_CLASS="com.king.gmms.GmmsLauncher"

DRY_RUN=false
FORCE=false
TARGETS=()

usage() {
    cat <<EOF
Usage: $0 [--config FILE] [--dry-run] [--force] [--any-host] [module|role ...]

Starts the modules of this machine: the host column of conf/a2p_modules.conf.
  --force     kill a module still running before starting it
  --any-host  start a module named on the command line although it runs on another machine

Examples:
  $0
  $0 core
  $0 CoreEngine3 MultiSmppServer2
  $0 --dry-run
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --config)
            shift
            MODULE_CONF="${1:-}"
            ;;
        --dry-run)
            DRY_RUN=true
            ;;
        --force)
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

mkdir -p "$RUN_DIR" "$LOG_DIR" "$GC_LOG_DIR"
export A2P_HOME

build_classpath() {
    local lib_path="$A2P_HOME/Gmms/WEB-INF/lib"
    local cp=""
    local lib
    if [ ! -d "$lib_path" ]; then
        echo "Library path not found: $lib_path" >&2
        return 1
    fi
    for lib in "$lib_path"/*.jar; do
        [ -e "$lib" ] || continue
        if [ -z "$cp" ]; then
            cp="$lib"
        else
            cp="$cp:$lib"
        fi
    done
    echo "$cp"
}

if ! CLASSPATH_VALUE="$(build_classpath)"; then
    if [ "$DRY_RUN" = true ]; then
        CLASSPATH_VALUE="$A2P_HOME/Gmms/WEB-INF/lib/*"
    else
        exit 1
    fi
fi

jvm_heap_args_for_profile() {
    case "$1" in
        core)
            echo "${A2P_JVM_CORE:--Xms2g -Xmx2g}"
            ;;
        server)
            echo "${A2P_JVM_SERVER:--Xms2g -Xmx2g}"
            ;;
        client)
            echo "${A2P_JVM_CLIENT:--Xms2g -Xmx2g}"
            ;;
        mqm)
            echo "${A2P_JVM_MQM:--Xms1g -Xmx1g}"
            ;;
        httpserver)
            echo "${A2P_JVM_HTTPSERVER:--Xms1g -Xmx1g}"
            ;;
        *)
            echo "${A2P_JVM_DEFAULT:--Xms1g -Xmx1g}"
            ;;
    esac
}

build_jvm_args() {
    local module="$1"
    local profile="$2"
    local heap_args extra_args

    heap_args="$(jvm_heap_args_for_profile "$profile")"
    # shellcheck disable=SC2206
    JVM_ARGS=( $heap_args )
    JVM_ARGS+=(
        "-Xss${A2P_JVM_XSS:-512k}"
        "-XX:+UseG1GC"
        "-XX:MaxGCPauseMillis=${A2P_GC_MAX_PAUSE_MS:-200}"
        "-XX:+ParallelRefProcEnabled"
        "-XX:+HeapDumpOnOutOfMemoryError"
        "-XX:HeapDumpPath=$GC_LOG_DIR"
        "-XX:+ExitOnOutOfMemoryError"
        "-Xlog:gc*,safepoint:file=$GC_LOG_DIR/${module}_gc.log:time,uptime,level,tags:filecount=5,filesize=50M"
        "-Dfile.encoding=${A2P_FILE_ENCODING:-UTF-8}"
        "-Duser.timezone=${A2P_USER_TIMEZONE:-Asia/Shanghai}"
        "-Djava.net.preferIPv4Stack=${A2P_PREFER_IPV4:-true}"
    )

    if [ -n "${A2P_JVM_EXTRA:-}" ]; then
        extra_args="${A2P_JVM_EXTRA}"
        # shellcheck disable=SC2206
        JVM_ARGS+=( $extra_args )
    fi
}

print_java_command() {
    printf '%q ' "$@"
    printf '\n'
}

find_module_pids() {
    local module="$1"
    ps -ef \
        | grep java \
        | grep -F -- "-Da2p_home=$A2P_HOME" \
        | grep -F -- "-Dmodule=$module" \
        | grep -F -- "$MAIN_CLASS" \
        | grep -v grep \
        | awk '{print $2}' \
        | grep -v "^$$$"
}

pid_file() {
    echo "$RUN_DIR/$1.pid"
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

run_custom_start() {
    local module="$1"
    local start_cmd="$2"
    echo "Starting custom module $module: $start_cmd"
    if [ "$DRY_RUN" = true ]; then
        return 0
    fi
    nohup sh -c "$start_cmd" > "$LOG_DIR/$module.out" 2>&1 &
    echo $! > "$(pid_file "$module")"
}

start_java_module() {
    local module="$1"
    local class_name="$2"
    local node_id="$3"
    local profile="$4"
    local pids
    pids="$(find_module_pids "$module")"
    if [ -n "$pids" ] && [ "$FORCE" != true ]; then
        echo "Module $module already running: $pids"
        return 0
    fi
    if [ -n "$pids" ] && [ "$FORCE" = true ]; then
        echo "Force option set, killing stale/running module $module: $pids"
        kill -9 $pids >/dev/null 2>&1
    fi

    build_jvm_args "$module" "$profile"
    echo "Starting module $module, class=$class_name, nodeId=$node_id, profile=$profile"
    if [ "$DRY_RUN" = true ]; then
        print_java_command "$JAVA_BIN" \
            "-Dmodule=$module" \
            "-DNodeID=$node_id" \
            "-Da2p_home=$A2P_HOME" \
            "-Dlog4j.configurationFile=$A2P_HOME/conf/log4j2.xml" \
            "${JVM_ARGS[@]}" \
            -cp "$CLASSPATH_VALUE" \
            "$MAIN_CLASS" start "$class_name"
        return 0
    fi
    nohup $JAVA_BIN \
        -Dmodule="$module" \
        -DNodeID="$node_id" \
        -Da2p_home="$A2P_HOME" \
        -Dlog4j.configurationFile="$A2P_HOME/conf/log4j2.xml" \
        "${JVM_ARGS[@]}" \
        -cp "$CLASSPATH_VALUE" \
        "$MAIN_CLASS" start "$class_name" \
        > "$LOG_DIR/$module.out" 2>&1 &
    echo $! > "$(pid_file "$module")"
}

start_line() {
    local line="$1"
    local enabled module role class_name node_id profile order start_cmd stop_cmd
    local host
    IFS='|' read -r enabled module role class_name node_id profile order start_cmd stop_cmd host <<EOF
$line
EOF
    [ "$enabled" = "1" ] || return 0
    is_selected "$module" "$role" || return 0
    if [ -n "${start_cmd:-}" ]; then
        run_custom_start "$module" "$start_cmd"
    else
        if [ -z "${class_name:-}" ]; then
            echo "Module $module has no class and no startCmd, skipped."
            return 1
        fi
        start_java_module "$module" "$class_name" "$node_id" "$profile"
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
                    echo "WARN: $module runs on $(a2p_host_of "$line"), started on this machine (--any-host)"
                    SELECTED+=("$line")
                else
                    echo "$module runs on $(a2p_host_of "$line"), not on this machine ($A2P_HOST_IDS); --any-host to start it here"
                    REFUSED=1
                fi
            else
                OTHERS="$OTHERS $module($(a2p_host_of "$line"))"
            fi
            ;;
        nohost)
            echo "$module has no host in $MODULE_CONF (some lines have one): not started on any machine"
            ;;
        bad)
            echo "$module: one host in the 10th column, not \"$(a2p_host_of "$line")\": not started"
            REFUSED=1
            ;;
    esac
done < "$MODULE_CONF"
if [ "$DRY_RUN" = true ] && [ -n "$OTHERS" ]; then
    echo "On other machines (not started here):$OTHERS"
fi
if [ "${#SELECTED[@]}" -eq 0 ]; then
    echo "No module of this machine matched targets: ${TARGETS[*]:-all}"
    exit 1
fi

for line in "${SELECTED[@]}"; do
    start_line "$line"
done

if [ "${#TARGETS[@]}" -eq 0 ] && [ "${A2P_START_UI:-true}" = "true" ] && [ -f /usr/local/smsui/bin/startUI.sh ]; then
    if [ "$DRY_RUN" = true ]; then
        echo "Starting UI (not in a dry run)"
    else
        echo "Starting UI..."
        . /usr/local/smsui/bin/startUI.sh
    fi
fi

[ "$REFUSED" -eq 0 ] || exit 1
