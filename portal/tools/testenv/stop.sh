#!/bin/sh
# Stop the test Portal and its nginx (by their own pid files only).
D=/usr/local/portal-test
[ -f $D/nginx/logs/nginx.pid ] && /usr/local/nginx/sbin/nginx -p $D/nginx/ -c conf/nginx.conf -s quit && echo "nginx stopped"
if [ -f $D/portal.pid ] && kill -0 $(cat $D/portal.pid) 2>/dev/null; then
    kill $(cat $D/portal.pid); for i in $(seq 1 30); do kill -0 $(cat $D/portal.pid) 2>/dev/null || break; sleep 1; done
    echo "portal stopped"
fi
