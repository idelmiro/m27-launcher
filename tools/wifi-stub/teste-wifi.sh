#!/system/bin/sh
# Teste 2 do dongle Wi-Fi (RTL8188CUS). Reversível: no fim descarrega tudo e volta a porta ao normal.
trap '' HUP
B=/system/bin/busybox
T=/data/local/tmp
O=/mnt/internal_sd/M27Launcher/wifi-teste2.txt
F=/sys/bus/platform/drivers/usb20_otg/force_usb_mode
ST=/sys/class/android_usb/android0/state
DR=0x2003e000   # GPIO2 dado; bit 31 = GPIO2_D7 = OTG_DRV_VBUS (liga os 5 V da porta)
log(){ echo "[$($B date +%H:%M:%S)] $*" >> $O; }
vbus(){ v=$($T/devmem $DR); echo "$v"; }
echo "== Teste Wi-Fi 2" > $O
log "modo: $(cat $F); USB: $(cat $ST); GPIO2 DR=$(vbus)"
log "esperando o cabo do PC sair (até 30 min)"
i=0
while [ "$(cat $ST)" != "DISCONNECTED" ]; do
  i=$((i+1)); [ $i -gt 900 ] && { log "cabo não saiu; nada feito"; exit 0; }
  sleep 2
done
log "cabo saiu; 30 s para ligar o dongle"
sleep 30
echo 1 > $F
sleep 4
d=$(vbus); log "porta em host; GPIO2 DR=$d (bit 31 = 5 V)"
case "$d" in 0x[89a-f]*) log "o kernel já ligou os 5 V";;
  *) $T/devmem $DR 0x80000000 0x80000000 >/dev/null; log "liguei os 5 V à mão: DR=$(vbus)";; esac
for t in 1 2 3 4 5 6 7 8 9 10 11 12; do
  $B grep -qi 0bda /sys/bus/usb/devices/*/idVendor 2>/dev/null && break; sleep 3
done
log "dispositivos USB:"
for d in /sys/bus/usb/devices/*; do [ -f $d/idVendor ] && echo "  $($B basename $d) $(cat $d/idVendor):$(cat $d/idProduct) $(cat $d/product 2>/dev/null)" >> $O; done
log "stub: $(insmod $T/m27_wifi_stub.ko 2>&1) | 8192cu: $(insmod /system/lib/modules/8192cu.ko 2>&1)"
sleep 6
$B grep -E "wlan|:" /proc/net/dev | $B cut -c1-60 >> $O
log "ifconfig: $(ifconfig wlan0 up 2>&1) $(ifconfig wlan0 2>&1)"
n=0
while [ $n -lt 4 ]; do
  n=$((n+1)); sleep 10
  log "busca $n:"
  iwlist wlan0 scan 2>&1 | $B grep -E "ESSID|Quality|Channel:|Encryption|No such|Interface" >> $O
done
iwconfig wlan0 >> $O 2>&1
lsmod >> $O
log "limpando: $(ifconfig wlan0 down 2>&1) $(rmmod wlan 2>&1) $(rmmod m27_wifi_stub 2>&1)"
$T/devmem $DR 0 0x80000000 >/dev/null
echo 0 > $F
echo 1 > /sys/bus/platform/drivers/usb20_otg/dwc_otg_conn_en
log "porta de volta ao normal (modo $(cat $F), DR=$(vbus)); pode religar o cabo"
chmod 666 $O
