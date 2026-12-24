#!/bin/bash
# Monta o índice do MTP de uma vez (ver LEIA-ME.md). Uso: tools/mtp/indexar.sh
set -e
ADB=${ADB:-adb}; T=$(mktemp -d)
$ADB shell "busybox ls -leAR /mnt/internal_sd > /data/local/tmp/lista.txt"
$ADB pull /data/local/tmp/lista.txt $T/lista.txt
python3 "$(dirname "$0")/indexar.py" $T/lista.txt $T/indice.sql
$ADB push $T/indice.sql /data/local/tmp/indice.sql
$ADB shell "am force-stop com.android.providers.media; D=/data/data/com.android.providers.media/databases; sqlite3 \$D/external.db < /data/local/tmp/indice.sql; chown u0_a13:u0_a13 \$D/*; rm /data/local/tmp/indice.sql /data/local/tmp/lista.txt; reboot"
