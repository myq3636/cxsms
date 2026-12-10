#!/bin/bash
# Builds cdr-replay.jar (JDK 11 or later): build.sh [javac]
D=$(cd "$(dirname "$0")" && pwd)
JAVAC=${1:-javac}
rm -rf "$D/build" && mkdir -p "$D/build" || exit 1
"$JAVAC" --release 11 -encoding UTF-8 -d "$D/build" $(find "$D/src" -name '*.java') || exit 2
(cd "$D/build" && jar cf "$D/cdr-replay.jar" replay) && echo "$D/cdr-replay.jar"
