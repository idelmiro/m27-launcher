#!/system/bin/sh
# M27 Launcher: ajudante de boot. Vai no console como /system/etc/install-recovery.sh, que o init.rc
# de fábrica roda como root no boot (serviço flash_recovery) e que não existe no sistema original.
#
# 1. Cores: o cartão (/mnt/internal_sd) é montado noexec e os cores de /sdcard/cores vêm cifrados;
#    o RetroArch só carrega os que o app de fábrica já decifrou em /data/data/com.emu/cores. Como o
#    launcher não enxerga essa pasta, aqui cada core pronto ganha a marca M27Launcher/cores/<core>.
# 2. Estados: este RetroArch ignora savestate_directory e grava em /data/data/com.emu/roms/SISTEMA/.
#    Essa pasta vira um link para M27Launcher/estados (o conteúdo antigo é copiado para lá e a pasta
#    original fica como roms.anterior), para o launcher mostrar os estados na aba Salvos.
# 3. Permissões: o cartão é ext4 sem FUSE, o que o RetroArch (com.emu) grava fica só para ele. As
#    pastas que o launcher divide com o RetroArch (estados e miniaturas, config) são liberadas, e
#    também os estados que ele grava junto das ROMs (jogos fora do banco de dados dele).
BB=/system/bin/busybox
D=/mnt/internal_sd/M27Launcher
DST=/data/data/com.emu/cores
M=$D/cores

# 4. Relógio: o M27 não tem relógio com bateria, a cada boot a data volta para 1970. Aqui a última
#    hora conhecida (gravada a cada minuto e quando o launcher acerta o relógio) volta no boot. O
#    tempo em que o console ficou desligado não tem como ser contado.
# 5. Tela: o launcher apaga a luz da tela quando fica parado (bl_power = 4); no boot ela sempre acende.
echo 0 > /sys/class/backlight/rk28_bl/bl_power 2>/dev/null

HORA=/data/local/m27-hora.txt
if [ "$($BB date +%Y)" -lt 2020 ] && [ -s $HORA ]; then
    $BB date -u -s "$(cat $HORA)" >/dev/null 2>&1
fi

n=0
while true; do
    if [ -d "$D" ] && [ -d /data/data/com.emu ]; then
        $BB mkdir -p $M
        $BB chmod 0777 $M
        if [ $n -eq 0 ]; then
            R=/data/data/com.emu/roms
            $BB mkdir -p $D/estados
            if [ -d $R ] && [ ! -L $R ]; then
                $BB cp -a $R/. $D/estados/ && $BB mv $R $R.anterior
            fi
            [ -e $R ] || $BB ln -s $D/estados $R
        fi
        if [ $((n % 4)) -eq 0 ]; then
            for f in $M/*_libretro_android.so; do [ -f "$f" ] && [ ! -f "$DST/$($BB basename $f)" ] && $BB rm -f "$f"; done
            for f in $DST/*_libretro_android.so; do [ -f "$f" ] && [ ! -f "$M/$($BB basename $f)" ] && echo ok > "$M/$($BB basename $f)"; done
            $BB chmod -R a+rwX $M 2>/dev/null
            $BB chmod a+x "$D" 2>/dev/null
            $BB chmod -R a+rwX "$D/estados" "$D/retroarch" 2>/dev/null
            # Para jogos que ele não conhece, o RetroArch grava os estados junto da ROM (só para ele).
            $BB chmod a+rw /mnt/internal_sd/roms/*/*.state* 2>/dev/null
        fi
        n=$((n + 1))
    fi
    if [ $((n % 60)) -eq 1 ] && [ "$($BB date +%Y)" -ge 2020 ]; then
        $BB date -u "+%Y-%m-%d %H:%M:%S" > $HORA.novo && $BB mv $HORA.novo $HORA
    fi
    sleep 1
done
