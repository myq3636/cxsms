#!/bin/bash

##################################################################################
#
#               A script for A2P stop framework
#
#
##################################################################################
command=java
a2p_home=/usr/local/a2p
a2p_libpath=$a2p_home/Gmms/WEB-INF/lib
libs=`ls $a2p_libpath/*.jar`
for lib in $libs
do
                a2p_libfile=$a2p_libfile:$lib
done
a2p_libfile=${a2p_libfile#:}
runableclass=com.king.mgt.util.StartupModuleManager
debug="-Xdebug -Xrunjdwp:transport=dt_socket,address=7890,server=y,suspend=y"
#command="$command -Da2p_home=$a2p_home $debug -cp $a2p_libfile $runableclass"
command="$command -Da2p_home=$a2p_home -cp $a2p_libfile $runableclass stop $@"
$command

find_a2p_pids() {
        local module="$1"
        if [ -n "$module" ] ; then
                ps -ef | grep java | grep -- "-Da2p_home=$a2p_home" | grep "com.king.gmms.GmmsLauncher" | grep -- "-Dmodule=$module " | grep -v grep | awk '{print $2}' | grep -v "^$$$"
        else
                ps -ef | grep java | grep -- "-Da2p_home=$a2p_home" | grep "com.king.gmms.GmmsLauncher" | grep -v grep | awk '{print $2}' | grep -v "^$$$"
        fi
}

stop_a2p_processes() {
        local module="$1"
        local pids=`find_a2p_pids "$module"`

        if [ -z "$pids" ] ; then
                return 0
        fi

        echo "Stopping A2P process(es): $pids"
        kill $pids >/dev/null 2>&1
        sleep 5

        local alive=""
        for pid in $pids
        do
                if kill -0 $pid >/dev/null 2>&1 ; then
                        alive="$alive $pid"
                fi
        done

        if [ -n "$alive" ] ; then
                echo "Force killing A2P process(es):$alive"
                kill -9 $alive >/dev/null 2>&1
        fi
}

if [ $# -gt 0 ] ; then
        for module in "$@"
        do
                stop_a2p_processes "$module"
        done
else
        stop_a2p_processes
fi

ui_home=/usr/local/smsui
###stop UI

