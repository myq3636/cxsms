#!/bin/sh
# Start the test Portal (19530) and its pages (nginx, 19531): docs/Portal测试环境说明.md. Secrets from secrets.env (root only).
D=/usr/local/portal-test
cd $D || exit 1
set -a; . $D/secrets.env; set +a
if [ -f $D/portal.pid ] && kill -0 $(cat $D/portal.pid) 2>/dev/null; then
    echo "portal already running: $(cat $D/portal.pid)"
else
    setsid nohup sh -c "echo \$\$ > $D/portal.pid; exec /usr/local/java/jdk1.8.0_481/bin/java -Xms256m -Xmx1g -XX:+UseG1GC -Duser.timezone=Asia/Shanghai -cp $D/app org.springframework.boot.loader.JarLauncher --spring.profiles.active=test" >> $D/logs/out.log 2>&1 < /dev/null &
    echo "portal starting"
fi
if [ -f $D/nginx/logs/nginx.pid ] && kill -0 $(cat $D/nginx/logs/nginx.pid) 2>/dev/null; then
    echo "nginx already running: $(cat $D/nginx/logs/nginx.pid)"
else
    /usr/local/nginx/sbin/nginx -p $D/nginx/ -c conf/nginx.conf && echo "nginx started"
fi
