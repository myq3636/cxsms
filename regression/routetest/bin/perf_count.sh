#!/bin/bash
# usage: perf_count.sh <result dir with summary.txt and soak.txt>: the message counts of a run and whether any was lost
D=$1
S=$D/summary.txt
sent=$(grep -m1 "^sent=" $D/soak.txt | cut -d= -f2)
respok=$(grep -m1 "^respOk=" $D/soak.txt | cut -d= -f2)
resperr=$(grep -m1 "^respErr=" $D/soak.txt | cut -d= -f2)
dr=$(grep -m1 "^dr=" $D/soak.txt | cut -d= -f2)
nodr=$(grep -m1 "^noDr=" $D/soak.txt | cut -d= -f2)
vend=$(grep -m1 "^submit_sm at the vendors:" $S | tr ' ' '\n' | grep "=" | cut -d= -f2 | awk '{s+=$1} END{print s+0}')
planned=$(grep -m1 "^MTs sent" $S | sed -E 's/.* of ([0-9]+) planned.*/\1/')
errs=$(grep -m1 "^MTs sent" $S | sed -E 's/.*send errors ([0-9]+).*/\1/')
echo "planned=$planned sent=$sent sendErrors=$errs submitRespOk=$respok submitRespErr=$resperr atVendors=$vend drToCustomers=$dr mtWithoutDr=$nodr"
echo "vendors-sent=$((vend - sent)) (>0: sent to a channel twice, <0: not sent)  dr-sent=$((dr - sent)) (<0: DRs missing)"
if [ "$vend" = "$sent" ] && [ "$dr" = "$sent" ] && [ "${nodr:-1}" = "0" ] && [ "${resperr:-1}" = "0" ]; then echo "COUNT: PASS (nothing lost, nothing twice)"; else echo "COUNT: CHECK"; fi
