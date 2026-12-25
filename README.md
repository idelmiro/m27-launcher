# M27 Launcher

<p align="center"><img src="docs/img/m27-capa.png" width="900" alt="Quatro consoles M27 com o launcher: Início, Sistemas em grade, lista de jogos e Salvos"></p>

[Português](#português) · [English](#english)

---

## Português

Um launcher novo para o console portátil **M27** (vendido também como SJGAM), feito para substituir o menu de fábrica. Ele mantém o Android de fábrica e os emuladores que já vêm no aparelho e troca só a interface.

> **Testado apenas no M27 com placa R10-V2.3.** O M19, M30, M31 e X2 usam o mesmo firmware, mas tela e botões podem ser diferentes. Use por sua conta e risco, sempre num **cartão cópia**.

### Telas

Versão atual: 0.14.0. As telas abaixo são da 0.13.0, no tema Clássico escuro, e o visual é o mesmo. Capturas apenas ilustrativas; o projeto não inclui capas nem jogos.

| Início | Sistemas |
|---|---|
| <img src="docs/img/m27-inicio.png" alt="Início"> | <img src="docs/img/m27-sistemas.png" alt="Sistemas"> |
| **Lista de jogos** | **Salvos** |
| <img src="docs/img/m27-lista.png" alt="Lista de jogos"> | <img src="docs/img/m27-salvos.png" alt="Salvos"> |

### O que ele faz

- Início "Destaque" (arte de fundo do jogo, continuar do último save) ou em fileira de capas
- Sistemas, Favoritos, Coleções e Salvos, em grade ou lista (SELECT alterna)
- Coleções próprias: criar, renomear, apagar, fixar no topo e ordenar
- Capas, artes de fundo e imagem do save como capa para jogos sem arte
- Cada save vai para um espaço novo, com aviso na tela; carregar pega o mais recente; a aba Salvos mostra todos com foto
- Proporção original de cada console, ocupando a altura toda da tela, sem esticar
- Temas: Clássico (escuro e claro), NEON//M27, LUME e ORBE
- Interface em português, inglês e espanhol, a partir da 0.14.0: o launcher pergunta o idioma na primeira vez que abre, e dá para trocar em START > Sistema > Idioma
- Menu START em submenus: brilho, volume, tema, apagar a tela parado, LEDs dos analógicos, controles, reiniciar e desligar
- ADB por USB; transferência de arquivos (MTP) com um passo extra, veja [tools/mtp/LEIA-ME.md](tools/mtp/LEIA-ME.md)

### Hardware

| Item | Detalhe |
|---|---|
| SoC | Rockchip RK3188 (4× Cortex-A9, Mali-400 MP4) |
| Memória | 512 MB de RAM, sem eMMC: liga direto do cartão microSD |
| Tela | 1024×600 |
| Sistema de fábrica | Android 4.4.2, kernel 3.0.36 |
| Sem | Wi-Fi e relógio com bateria (a hora não é mantida desligado) |

Mais detalhes em [docs/hardware-m27.md](docs/hardware-m27.md).

### Compilar

Requisitos: JDK 17 e Android SDK (Gradle 8.7, AGP 8.5.2).

```sh
./gradlew assembleDebug
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`, assinado com a chave de debug do seu PC. Guarde essa chave (`~/.android/debug.keystore`): as atualizações precisam da mesma assinatura. A build `release` sai sem assinatura e não instala assim.

### Instalar

1. **Faça uma cópia do seu cartão original e guarde o original.** Os cartões que vêm com o console costumam ser ruins e falsos no tamanho.
2. **Ainda no menu de fábrica, abra um jogo de cada console que você usa.** É ele que prepara os núcleos do RetroArch; sem isso o launcher avisa que o console não está pronto.
3. Com o cartão cópia no PC (Linux; o script usa `debugfs` e `cpio`), instale o launcher e depois ligue o ADB por USB:

```sh
sudo tools/instalar-no-cartao.sh /dev/sdX
sudo tools/instalar-no-cartao.sh /dev/sdX --adbd --sem-adb-rede
```

São dois comandos: com `--adbd` ou `--sem-adb-rede` o script não instala o APK. O primeiro coloca o launcher em `/system/priv-app`, e ele passa a ser a tela inicial. O segundo liga o ADB por USB: o `adbd` é copiado do próprio cartão (ramdisk); o código-fonte deste repositório não inclui nenhum arquivo do fabricante.

Para desativar de vez o menu de fábrica, com o console ligado no cabo:

```sh
adb shell pm disable com.emu/com.junction.fire.gametemplate.GameTemplate
```

Depois disso, atualizações podem ser feitas por ADB:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Voltar ao original

Se você desativou o menu de fábrica, reative-o **antes** de remover o launcher:

```sh
adb shell pm enable com.emu/com.junction.fire.gametemplate.GameTemplate
```

Depois, com o cartão no PC:

```sh
sudo tools/instalar-no-cartao.sh /dev/sdX --remover
```

Ou grave de volta a cópia do cartão original.

### Jogos, capas e artes

O código-fonte deste repositório **não contém** ROMs, BIOS, saves, cores nem arquivos do fabricante. Coloque seus próprios jogos em `roms/<SISTEMA>/`, pelo cabo USB (MTP) ou com `adb push`.

A imagem de cartão pronta fica nas [Releases](https://github.com/idelmiro/m27-launcher/releases). Ela traz o firmware do fabricante e emuladores/cores de terceiros, que não são cobertos pela GPL-3.0: cada um segue sua própria licença. ROMs, BIOS e jogos continuam de fora.

- `tools/capas.py` baixa capas do projeto libretro-thumbnails.
- `tools/fundos.py` baixa artes de fundo da base pública do LaunchBox.

As imagens são baixadas no seu PC, para uso pessoal. Os scripts usam o `adb` do PATH; para outro, defina a variável `ADB`.

### Avisos

Os scripts escrevem direto no cartão (`/dev/sdX`). Confira o dispositivo duas vezes: eles recusam o disco do sistema, discos com partição montada e cartões sem o formato da Rockchip, e têm `--dry-run`, mas um erro de dispositivo pode apagar dados.

### Créditos e licenças

- Código: GPL-3.0, veja [LICENSE](LICENSE)
- `tools/wifi-stub/m27_wifi_stub.c` (módulo do kernel): GPL-2.0
- Fontes Chakra Petch, Share Tech Mono, Pixelify Sans e Manrope: SIL Open Font License
- Ícones dos consoles: libretro/retroarch-assets, CC BY 4.0
- Emuladores: RetroArch e PPSSPP, que já vêm no firmware do console

---

## English

A new launcher for the **M27** handheld (also sold as SJGAM), replacing the stock menu. It keeps the stock Android and the emulators that ship with the device and replaces only the interface.

> **Tested only on the M27 with an R10-V2.3 board.** The M19, M30, M31 and X2 share the same firmware, but the screen and buttons may differ. Use at your own risk, always on a **copy of your SD card**.

### Screenshots

Current version: 0.14.0. The screens below are from 0.13.0, Classic dark theme, shown in Portuguese; the look is the same. Screenshots are for illustration only; the project does not include box art or games.

| Home | Systems |
|---|---|
| <img src="docs/img/m27-inicio.png" alt="Home"> | <img src="docs/img/m27-sistemas.png" alt="Systems"> |
| **Game list** | **Saves** |
| <img src="docs/img/m27-lista.png" alt="Game list"> | <img src="docs/img/m27-salvos.png" alt="Saves"> |

### Features

- "Highlight" home screen (game background art, resume from the last save) or a cover row
- Systems, Favorites, Collections and Saves, as grid or list (SELECT toggles)
- Custom collections: create, rename, delete, pin and reorder
- Box art, background art, and the save screenshot as cover for games without art
- Every save goes to a new slot with an on-screen notice; load picks the newest; the Saves tab shows them all with pictures
- Original aspect ratio per console, full screen height, no stretching
- Themes: Classic (dark and light), NEON//M27, LUME and ORBE
- Interface in Portuguese, English and Spanish, since 0.14.0: the launcher asks for the language the first time it opens, and you can change it in START > System > Language
- START menu with submenus: brightness, volume, theme, screen timeout, stick LEDs, controls, restart and power off
- USB ADB; file transfer (MTP) needs an extra step, see [tools/mtp/LEIA-ME.md](tools/mtp/LEIA-ME.md) (in Portuguese)

### Hardware

| Item | Detail |
|---|---|
| SoC | Rockchip RK3188 (4× Cortex-A9, Mali-400 MP4) |
| RAM | 512 MB, no eMMC: boots straight from the microSD card |
| Screen | 1024×600 |
| Stock OS | Android 4.4.2, kernel 3.0.36 |
| No | Wi-Fi or battery-backed clock (time is lost when powered off) |

More in [docs/hardware-m27.md](docs/hardware-m27.md) (in Portuguese).

### Build

Requires JDK 17 and the Android SDK (Gradle 8.7, AGP 8.5.2).

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`, signed with your PC's debug key. Keep that key (`~/.android/debug.keystore`): updates need the same signature. The `release` build is unsigned and won't install as is.

### Install

1. **Copy your original card and keep the original safe.** Stock cards are often poor quality and fake-sized.
2. **While still on the stock menu, open one game for each console you use.** The stock menu is what prepares the RetroArch cores; without this the launcher reports that console as not ready.
3. With the copy card in a Linux PC (the script uses `debugfs` and `cpio`), install the launcher, then enable USB ADB:

```sh
sudo tools/instalar-no-cartao.sh /dev/sdX
sudo tools/instalar-no-cartao.sh /dev/sdX --adbd --sem-adb-rede
```

These are two commands: with `--adbd` or `--sem-adb-rede` the script does not install the APK. The first places the launcher in `/system/priv-app`, where it becomes the home screen. The second enables USB ADB: `adbd` is copied from your own card (ramdisk); the source code in this repository includes no vendor files.

To disable the stock menu for good, with the console connected by cable:

```sh
adb shell pm disable com.emu/com.junction.fire.gametemplate.GameTemplate
```

Later updates can go over ADB:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Revert

If you disabled the stock menu, enable it again **before** removing the launcher:

```sh
adb shell pm enable com.emu/com.junction.fire.gametemplate.GameTemplate
```

Then, with the card in the PC:

```sh
sudo tools/instalar-no-cartao.sh /dev/sdX --remover
```

Or write back your original card copy.

### Games, box art and backgrounds

The source code in this repository **does not contain** ROMs, BIOS, saves, cores or vendor files. Copy your own games into `roms/<SYSTEM>/`, over USB (MTP) or with `adb push`.

The ready-made card image is in [Releases](https://github.com/idelmiro/m27-launcher/releases). It includes the vendor firmware and third-party emulators/cores, which are not covered by GPL-3.0: each follows its own license. ROMs, BIOS and games are still not included.

- `tools/capas.py` downloads box art from libretro-thumbnails.
- `tools/fundos.py` downloads background art from the public LaunchBox database.

Images are downloaded on your PC, for personal use. The scripts use `adb` from your PATH; set the `ADB` variable to use another one.

### Warnings

The scripts write directly to the card (`/dev/sdX`). Double-check the device: they refuse the system disk, disks with mounted partitions and cards without the Rockchip layout, and support `--dry-run`, but picking the wrong device can erase data.

### Credits and licenses

- Code: GPL-3.0, see [LICENSE](LICENSE)
- `tools/wifi-stub/m27_wifi_stub.c` (kernel module): GPL-2.0
- Chakra Petch, Share Tech Mono, Pixelify Sans and Manrope fonts: SIL Open Font License
- Console icons: libretro/retroarch-assets, CC BY 4.0
- Emulators: RetroArch and PPSSPP, as shipped in the console firmware
