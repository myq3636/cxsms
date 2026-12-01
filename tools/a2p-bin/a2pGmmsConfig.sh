#!/bin/bash
# Each machine has its own Gmms/GmmsConfig.properties (only conf/ is shared); they must be the same apart from the
# keys of the machine itself (ServerIP, NodeID; A2P_GMMS_LOCAL_KEYS). The machines swap their files through the shared
# conf/gmmsconfig/ (docs/两台机器全新部署手册.md 9.8):
#   check          publish this machine's file there, compare it with every other machine's published file
#   pull SERVERIP  take the file the machine SERVERIP published, keep this machine's own keys (a backup is made)
# Values of keys with pass / pwd in their name are never printed.

set -u

A2P_HOME="${A2P_HOME:-/usr/local/a2p}"
GMMS_CONF="${A2P_GMMS_CONF:-$A2P_HOME/Gmms/GmmsConfig.properties}"
SHARE_DIR="${A2P_GMMS_SHARE_DIR:-$A2P_HOME/conf/gmmsconfig}"
LOCAL_KEYS="${A2P_GMMS_LOCAL_KEYS:-ServerIP NodeID}"

usage() {
    echo "Usage: $0 check | pull SERVERIP"
    exit 2
}

# the value of a key in a properties file ("key = value" or "key=value"; the last one counts)
value_of() {
    awk -v k="$2" '{ sub(/\r$/, "") } /^[[:space:]]*[#!]/ { next }
        { i = index($0, "="); if (i == 0) next; key = substr($0, 1, i - 1); gsub(/^[ \t]+|[ \t]+$/, "", key)
          if (key == k) { v = substr($0, i + 1); gsub(/^[ \t]+|[ \t]+$/, "", v); found = v } }
        END { print found }' "$1"
}

# key=value lines without comments, spaces, \r and this machine's keys; sorted; passwords masked when $2 = mask
normalized() {
    awk -v skip=" $LOCAL_KEYS " -v mask="${2:-}" '{ sub(/\r$/, "") } /^[[:space:]]*([#!]|$)/ { next }
        { i = index($0, "="); if (i == 0) next; key = substr($0, 1, i - 1); v = substr($0, i + 1)
          gsub(/^[ \t]+|[ \t]+$/, "", key); gsub(/^[ \t]+|[ \t]+$/, "", v)
          if (index(skip, " " key " ")) next
          if (mask == "mask" && tolower(key) ~ /pass|pwd/) v = "******"
          last[key] = v }
        END { for (k in last) print k "=" last[k] }' "$1" | LC_ALL=C sort
}

[ -f "$GMMS_CONF" ] || { echo "No $GMMS_CONF"; exit 1; }
ME="$(value_of "$GMMS_CONF" ServerIP)"
[ -n "$ME" ] || { echo "No ServerIP in $GMMS_CONF: it names this machine's copy in $SHARE_DIR"; exit 1; }
mkdir -p "$SHARE_DIR" && chmod 700 "$SHARE_DIR"

case "${1:-}" in
check)
    cp -p "$GMMS_CONF" "$SHARE_DIR/$ME.properties" && chmod 600 "$SHARE_DIR/$ME.properties"
    others=0; differ=0
    for f in "$SHARE_DIR"/*.properties; do
        [ "$f" = "$SHARE_DIR/$ME.properties" ] && continue
        [ -e "$f" ] || continue
        others=$((others + 1))
        other="$(basename "$f" .properties)"
        echo "== $ME vs $other (published $(date -r "$f" '+%F %T'))"
        out="$(diff <(normalized "$GMMS_CONF" mask) <(normalized "$f" mask) | grep '^[<>]' | sed -e "s/^</  only here ($ME):/" -e "s/^>/  only there ($other):/")"
        if [ -n "$out" ]; then
            echo "$out"; differ=1
        else
            echo "  same (apart from: $LOCAL_KEYS)"
        fi
        for k in $LOCAL_KEYS; do
            echo "  $k: here=$(value_of "$GMMS_CONF" "$k") there=$(value_of "$f" "$k")"
        done
    done
    [ "$others" -gt 0 ] || echo "No other machine has published its file yet: run $0 check there"
    echo "(another machine's copy is as of its last check: run check there too after changing its file)"
    exit $differ
    ;;
pull)
    [ $# -eq 2 ] || usage
    src="$SHARE_DIR/$2.properties"
    [ -f "$src" ] || { echo "No $src: run $0 check on $2 first"; exit 1; }
    [ "$2" != "$ME" ] || { echo "$2 is this machine"; exit 1; }
    bak="$GMMS_CONF.bak.$(date +%Y%m%d%H%M%S)"
    cp -p "$GMMS_CONF" "$bak"
    tmp="$(mktemp)"
    # every line of theirs; this machine's keys keep this machine's values (added at the end when theirs has none,
    # left out when this machine has none)
    awk -v keys=" $LOCAL_KEYS " -v own="$bak" '
        BEGIN { while ((getline l < own) > 0) { sub(/\r$/, "", l); if (l ~ /^[[:space:]]*[#!]/) continue
                    i = index(l, "="); if (i == 0) continue; k = substr(l, 1, i - 1); gsub(/^[ \t]+|[ \t]+$/, "", k)
                    if (index(keys, " " k " ")) mine[k] = l } }
        { line = $0; sub(/\r$/, "", line); i = index(line, "=")
          if (line !~ /^[[:space:]]*[#!]/ && i > 0) { k = substr(line, 1, i - 1); gsub(/^[ \t]+|[ \t]+$/, "", k)
              if (k in mine) { if (!(k in done)) print mine[k]; done[k] = 1; next }
              if (index(keys, " " k " ")) { print "  not taken: " k " (this machine has none of its own)" > "/dev/stderr"; next } }
          print line }
        END { for (k in mine) if (!(k in done)) print mine[k] }' "$src" > "$tmp"
    cat "$tmp" > "$GMMS_CONF" && rm -f "$tmp"
    echo "Took $src, kept this machine's $LOCAL_KEYS; backup $bak"
    diff <(normalized "$bak" mask) <(normalized "$GMMS_CONF" mask) | grep '^[<>]' | sed -e 's/^</  before:/' -e 's/^>/  now:   /'
    echo "Hot-reloadable keys: RELOAD_GMMS_CONFIG@<module>; the others need the modules of this machine restarted"
    ;;
*)
    usage
    ;;
esac
