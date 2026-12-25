#!/bin/sh
# Simula o resultado da preparação do cartão (primeiro boot da imagem pronta), para testar o aviso
# do launcher sem gravar um cartão. Precisa do console ligado no cabo, com ADB.
#
#   tools/simular-preparo.sh pronto [MB]   "Cartão pronto: 14,1 GB" (MB = área de jogos em MiB)
#   tools/simular-preparo.sh falhou        aviso de que o cartão não foi preparado por completo
#   tools/simular-preparo.sh limpar        apaga o arquivo e a lembrança de que o aviso já apareceu
#
# "pronto" e "falhou" também reabrem o launcher, com o aviso liberado para aparecer de novo.
# Só mexe no arquivo do preparo e na preferência preparo_visto. Para outro adb, use a variável ADB.
set -e
ADB=${ADB:-adb}
ARQ=/data/local/m27-preparo.txt
PREFS=/data/data/br.m27.launcher/shared_prefs/m27.xml
BB=/system/bin/busybox

# Tira a preferência com o launcher fechado (ele guarda as preferências na memória). O arquivo é
# reescrito com cat, para continuar com o mesmo dono e as mesmas permissões. O launcher é a tela
# inicial, então o Android o reabre na hora; por isso ele é fechado de novo no fim.
esquecer() {
    "$ADB" shell "am force-stop br.m27.launcher
if [ -f $PREFS ]; then
  T=/data/local/tmp/m27-prefs.xml
  $BB grep -v 'name=\"preparo_visto\"' $PREFS > \$T
  if $BB grep -q '</map>' \$T; then cat \$T > $PREFS; fi
  rm \$T
fi
am force-stop br.m27.launcher"
}

abrir() {
    "$ADB" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
}

case "$1" in
    pronto)
        MB=${2:-13414}
        case "$MB" in *[!0-9]*) echo "MB precisa ser um número" >&2; exit 2;; esac
        "$ADB" shell "echo estado=pronto > $ARQ; echo tentativa=1 >> $ARQ; echo area_mb=$MB >> $ARQ; chmod 644 $ARQ"
        esquecer; abrir ;;
    falhou)
        "$ADB" shell "echo estado=falhou > $ARQ; echo tentativa=3 >> $ARQ; chmod 644 $ARQ"
        esquecer; abrir ;;
    limpar)
        "$ADB" shell "rm -f $ARQ"
        esquecer; abrir ;;
    *)
        sed -n '2,11s/^# \{0,1\}//p' "$0"; exit 2 ;;
esac
