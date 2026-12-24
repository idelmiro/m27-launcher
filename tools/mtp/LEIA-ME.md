# Transferência de arquivos pelo cabo (MTP)

A ROM de fábrica não trazia o app que serve o MTP (com.android.providers.media). Como foi feito (16/12/2026):

1. App MediaProvider tirado da imagem oficial android-19 (armeabi-v7a, 4.4.2), convertido de odex
   com baksmali 3.0.9 (`deodex -a 18`, bootclasspath dos .odex do próprio console).
2. Ajuste para o armazenamento do M27 (ext4, marcado como removível): em `attachVolume` a chamada
   `Environment.isExternalStorageRemovable()` virou `const/4 v0, 0x0` (usa sempre external.db).
3. Montado de novo com smali, assinado com a chave de debug, instalado em
   `/system/priv-app/MediaProvider.apk`. O APK não é distribuído neste repositório: é preciso gerar o seu com os passos acima.
4. Modo USB: `persist.sys.usb.config=mtp,adb` em `/data/property` **e** em `/system/build.prop`
   (o Android lê o build.prop por cima; antes era `mass_storage,adb`). Cópia do build.prop original
   em `backups/build.prop-*-antes-mtp`.
5. O escaneamento do Android sozinho demora horas com ~40 mil arquivos; o índice foi montado de uma
   vez com `indexar.py` (lista do console → SQL → sqlite3 no external.db, com o MediaProvider parado).
6. O launcher (0.4.3, `PcFiles.java`) põe no índice os estados salvos novos ao voltar de um jogo.
   Arquivos copiados pelo PC entram sozinhos. Outros criados no console só aparecem após novo escaneamento.

## Desfazer
```
adb shell mount -o remount,rw /system
adb push backups/build.prop-<data>-antes-mtp /system/build.prop
adb shell "chmod 644 /system/build.prop; setprop persist.sys.usb.config mass_storage,adb; rm /system/priv-app/MediaProvider.apk; sync; reboot"
```
