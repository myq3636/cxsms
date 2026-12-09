#!/bin/bash
# the gateway monitor preview (GwPreviewServer): port 19527, database gwm_preview of the test MySQL
D=/usr/local/gw-preview
G=/usr/local/a2p/Gmms/GmmsConfig.properties
DBU=$(grep "^DS_gmms_Login=" $G | cut -d= -f2-)
export DB_PASSWORD=$(grep "^DS_gmms_Password=" $G | cut -d= -f2-)
cd $D
exec nice java -Dlogback.configurationFile=/usr/local/gw-preview/logback.xml -Xms128m -Xmx256m -XX:+UseSerialGC -Duser.timezone=Asia/Shanghai -cp "classes:lib/*" \
  -Dport=19527 -Dapp=$D/app -Dmappers=$D/mappers/GwMetricMapper.xml,$D/mappers/GwMetricQueryMapper.xml \
  -Ddb.url="jdbc:mysql://172.19.4.38:3306/gwm_preview?useSSL=false&allowPublicKeyRetrieval=true&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai" \
  -Ddb.user="$DBU" -Dagent.host=gw-test-1 -Dagent.secretFile=$D/agent.secret -Dnames=$D/names.txt \
  -Dbasic.user=gw -Dbasic.passwordFile=$D/basic.password GwPreviewServer
