# M27: hardware, para um futuro sistema Linux

Os dados foram coletados em 16/12/2026 de duas fontes, ambas só lidas, sem nada gravado:
- o próprio console, pelo ADB com root;
- a imagem do cartão original (`m27-stock.img`).

Os arquivos `.txt` citados no texto são os dados brutos da coleta e não estão neste repositório. Quando um dado foi deduzido e não lido diretamente, isso está dito.

## Resumo

| Item | Valor |
|---|---|
| SoC | Rockchip **RK3188** (o kernel diz `rk3188+`, ou seja, RK3188T/“plus”): 4× Cortex-A9 r3p0, NEON, VFPv3 |
| Placa (kernel) | `arch/arm/mach-rk3188/board-rk3188-ds1006h.c`, Hardware `RK30board`, MACHINE 3066 |
| RAM | 512 MB (MemTotal 524288 kB), RAM física em 0x60000000–0x7c7fffff. DDR a 300 MHz. Uma nota anterior cita DDR3 K4B2G1646C; não confirmei aqui |
| GPU | Mali-400 **MP4** (4 PP + GP), driver `mali.ko`/`ump.ko` **r3p2-01rel0**, API 19 |
| Tela | Painel nativo **600×1024 em retrato**, girado 90° pelo Android (`ro.sf.hwrotation=90`), o que dá 1024×600 em paisagem. Ligado ao LCDC1, dclk 76,8 MHz, ARGB8888 |
| Chip auxiliar | **RK616** no i2c-4, endereço 0x50: codec de áudio, ponte LVDS/MIPI e HDMI |
| Áudio | ALSA card0 `RK_RK616_TINY` (I2S1 → RK616), card1 `ROCKCHIP-SPDIF` |
| Controles | `rk29-keypad`: botões por GPIO e analógico por ADC. Há também um gamepad USB interno, “Twin USB Joystick” 0810:0001 (ver Entrada) |
| Armazenamento | Só o cartão SD (não há NAND/eMMC soldado), que o driver fechado `rk30xxnand_ko` apresenta como MTD |
| USB | OTG `dwc_otg` (usb20_otg, ligado ao PC) e host `usb20_host` (o gamepad interno está nele) |
| Energia | Bateria Li-ion lida pelo ADC (`rk30-battery`), sem PMIC no i2c. Fontes: ac, usb, battery |
| Wi-Fi/BT | Ausente. Os módulos estão no /system, mas não há chip; o SDIO (`rk29_sdmmc.1`) fica sem uso |
| Kernel de fábrica | Linux **3.0.36+** (#2128 SMP PREEMPT, 23/03/2026, gcc 4.6), sem `/proc/config.gz` e sem log do kernel acessível |

## 1. SoC e CPU

- `/proc/cpuinfo`: ARMv7 rev 0, CPU part 0xc09 (Cortex-A9), variant 0x3, 4 núcleos, BogoMIPS 1631.
- efuse: `/sys/devices/system/cpu/efuse_val` (valor omitido: identifica o aparelho). `soc`: `rk3188+`.
- **Frequências**
  - cpufreq `rk3188` (versão 2.2) anuncia só **1416 MHz** (min = max = 1416000), governor `interactive`.
  - Porém o relógio real (`arm_pll`) estava em **1008 MHz** e `cpuinfo_cur_freq` dava 1008000. Ou seja, o driver limita a frequência por baixo dos panos (limite térmico/DVFS da Rockchip).
  - Não há tabela de tensões visível: os reguladores aparecem só como `dummy`.
- **Clocks** (`clocks.txt`, de `/proc/clocks`)
  - xin24m 24 MHz
  - general_pll 768 MHz
  - codec_pll 297 MHz
  - ddr_pll 300 MHz
  - aclk_gpu 384 MHz (desligado em repouso)
  - aclk_lcdc1 297 MHz
  - dclk_lcdc1 76,8 MHz
  - hclk_lcdc1 96 MHz
- **Temperatura:** não há `/sys/class/thermal` nem `hwmon`. O tsadc não está exposto neste kernel.
- **Domínios de energia:** pd_gpu, pd_vio (lcdc0/1, ipp, rga, cif0), pd_peri.

## 2. Memória e mapa de E/S (`/proc/iomem`)

```
10090000 Mali GP/L2/MMU/PP0-3 (até 1009f100)
10104000 VPU (vepu/vdpu)
1010c000 LCDC0      1010e000 LCDC1 (em uso)
10110000 IPP        10114000 RGA
1011a000 I2S1       1011e000 SPDIF
10124000 UART0 (rk_serial.0)
10180000 USB OTG    101c0000 USB host
10218000 SDIO (rk29_sdmmc.1)   1021c000 eMMC ctrl   10500000 NANDC
2002d000 I2C0  2002f000 I2C1  20056000 I2C2  2005a000 I2C3  2005e000 I2C4
2004c000 WDT   2006c000 SARADC   20018000/20078000 PL330 DMA
60000000-7c7fffff RAM     7c800000 fb2     7d000000 fb0
```

## 3. Boot e partições (do cartão original)

- **MBR:** uma única partição tipo **0x0b (FAT32)** de 2646016 a 30716279. O conteúdo dela, porém, é **ext4**: é a partição “user”, que vira `/mnt/internal_sd`. Por isso o Windows enxerga a partição mas não consegue abri-la.
- **Setor 64:** idbloader/loader da Rockchip (cifrado com RC4, como é padrão nos loaders RK). Ele vem antes de tudo.
- **Setor 8192 (0x2000):** bloco `PARM`, com o parameter. Todos os offsets do mtdparts contam a partir daqui.
  ```
  FIRMWARE_VER:4.4.2  MACHINE_MODEL:rk30sdk  MACHINE_ID:007  MANUFACTURER:RK30SDK
  MAGIC: 0x5041524B  ATAG: 0x60000800  MACHINE: 3066  CHECK_MASK: 0x80
  KERNEL_IMG: 0x60408000
  CMDLINE:console=ttyFIQ0 androidboot.console=ttyFIQ0 init=/init initrd=0x62000000,0x00800000
  mtdparts=rk29xxnand:0x00002000@0x00002000(misc),0x00006000@0x00004000(kernel),
  0x00008000@0x0000a000(boot),0x0000e000@0x00012000(recovery),0x00020000@0x00020000(backup),
  0x00040000@0x00040000(cache),0x00100000@0x00080000(userdata),0x00002000@0x00180000(metadata),
  0x00002000@0x00182000(kpanic),0x00100000@0x00184000(system),-@0x00284000(user)
  ```
- **Partições.** Os offsets estão em setores de 512 bytes, contados a partir do setor 8192; somando 8192 tem-se o setor absoluto no cartão.

  | nome | offset | tamanho | conteúdo |
  |---|---|---|---|
  | misc | 0x2000 | 4 MB | |
  | kernel | 0x4000 | 12 MB | cabeçalho `KRNL` + **Image ARM sem compressão** (7.049.252 bytes) |
  | boot | 0xa000 | 16 MB | `KRNL` + ramdisk gzip |
  | recovery | 0x12000 | 28 MB | |
  | backup | 0x20000 | 64 MB | |
  | cache | 0x40000 | 128 MB | ext4 |
  | userdata | 0x80000 | 512 MB | ext4 (/data) |
  | metadata, kpanic | 0x180000 / 0x182000 | 4 MB cada | |
  | system | 0x184000 | 512 MB | ext4, rótulo “system” |
  | user | 0x284000 | resto (~13,4 GB) | ext4 (/mnt/internal_sd), mas declarada como FAT32 no MBR |

- **Cmdline real em execução:** a mesma do parameter, exceto `initrd=0x62000000,0x00150000`, e mais `bootver=0000-00-00#0.00 firmware_ver=4.4.2`.
- **Console de debug:** `ttyFIQ0` (fiq_debugger, que costuma ficar na UART2 do RK3188, em 0x20064000). Não achei os pads na placa (marcada R10-V2.3). Sem UART não há como ver o boot.

## 4. Kernel de fábrica

- Linux 3.0.36+, SDK Rockchip RK30 Android 4.4.2 (`rk3188-eng 4.4.2 KOT49H eng.hello.20260318 test-keys`).
- Não há `/proc/config.gz` nem IKCONFIG no Image.
- `dmesg` e `/proc/kmsg` vêm vazios, e `last_kmsg` só tem espaços: o log do kernel não fica acessível pelo userspace.
- **Módulos carregados:** `rk30xxnand_ko` (fechado, é o acesso ao cartão), `mali`, `ump`, `drmboot`, `rk29_ipp`.
- **Módulos presentes e não usados:** Wi-Fi Realtek (8188eu, 8189es, 8192cu, 8723as/au), esp8089, e outros (lista em `modules_files.txt`).
- **Arquivos-fonte citados no Image** (lista em `kernel-arquivos-fonte.txt`):
  - `drivers/input/keyboard/rk29_keys.c`
  - `drivers/mmc/host/rk29_sdmmc.c`, `rkemmc.c`
  - `drivers/usb/dwc_otg/*`
  - `drivers/video/rockchip/screen/lcd.h`
  - `rk616-lvds`, `rk3188_lcdc`
- Strings do kernel citam “N-Trig Touchscreen”, mas **não há touch** no console (nenhum dispositivo de toque em `/proc/bus/input`).

## 5. Tela e vídeo

- **fb0:** 600×1024, 32 bpp, stride 2432, virtual 608×3072 (triple buffer), fps informado 95.
  - Win0 no LCDC1, com x_st 61 / y_st 26: são o início da área ativa, o que dá uma ideia de hsync+hback e vsync+vback.
  - Buffer físico em 0x7d000000 (8 MB). Também existe um fb2 em 0x7c800000.
- **Saída:** LCDC1 vai ao painel, provavelmente via **RK616 LVDS**: o driver `rk616-lvds` existe e o RK616 está ativo. O tipo exato de interface (RGB direto ou LVDS) precisa ser confirmado pelos registradores do LCDC1/RK616.
  - Registradores do RK616 lidos em `i2c_rk616_regs.txt` (core e hdmi).
- **Timings exatos:** não estão expostos. Para obtê-los: ler os registradores do LCDC1 em 0x1010e000 (DSP_HTOTAL_HS_END, DSP_HACT_ST_END etc.) por `/dev/mem` com uma ferramenta que tenha `devmem`, ou desmontar o board file do Image.
- **Backlight:** `rk28_bl` (`rk29_backlight`), PWM, max_brightness 255.
  - A curva é **não linear**:

    | brightness | 10 | 30 | 60 | 100 | 128 | 160 | 200 | 230 | 255 |
    |---|---|---|---|---|---|---|---|---|---|
    | actual | 0 | 4 | 15 | 40 | 65 | 101 | 157 | 208 | 255 |

  - Faixa confortável: 45–185. `ro.rk.def_brightness=80`.
- **HDMI:** o RK616 tem HDMI, e existem o driver `rk616-hdmi` e o switch `hdmi` (estado 0). Não sei se a placa tem conector.
- **Outros blocos de vídeo:** VPU (decodificador por hardware), RGA (2D) e IPP também estão presentes.

## 6. Entrada (botões e analógicos)

- **`rk29-keypad`** (event0, driver `rk29_keys.c`)
  - Códigos: KEY_UP/LEFT/RIGHT/DOWN (103/105/106/108) e BTN_JOYSTICK…BTN_BASE4 (288–297).
  - KEY_0, KEY_MINUS (11/12 = volume − / +), KEY_W/A/S/D, KEY_WAKEUP.
  - Eixos: ABS_X e ABS_Y 0–255 (analógico pelo **SARADC**; `get_adc_value` deu 265 em repouso). ABS_Z e ABS_RZ de −1 a 1.
- **Botões por GPIO** (das IRQs de `/proc/interrupts`)
  - Número GPIO = IRQ − 160. Bancos de 32: GPIOn_Xm, com X = A–D de 8 em 8. Essa conversão é **dedução**: falta confirmar com o board file.

  | nome no kernel | gpio | pino |
  |---|---|---|
  | l1 | 0 | GPIO0_A0 |
  | r1 | 1 | GPIO0_A1 |
  | abs_B | 3 | GPIO0_A3 |
  | abs_Y | 4 | GPIO0_A4 |
  | start | 5 | GPIO0_A5 |
  | abs_A | 7 | GPIO0_A7 |
  | abs_up | 10 | GPIO0_B2 |
  | abs_X | 11 | GPIO0_B3 |
  | abs_letf | 12 | GPIO0_B4 |
  | abs_right | 15 | GPIO0_B7 |
  | headset_input | 29 | GPIO0_D5 |
  | key_Y | 31 | GPIO0_D7 |
  | r2 | 36 | GPIO1_A4 |
  | right | 37 | GPIO1_A5 |
  | select | 38 | GPIO1_A6 |
  | vol- | 39 | GPIO1_A7 |
  | abs_down | 42 | GPIO1_B2 |
  | letf | 43 | GPIO1_B3 |
  | l2 | 45 | GPIO1_B5 |
  | vol+ | 47 | GPIO1_B7 |
  | up | 60 | GPIO1_D4 |
  | down | 61 | GPIO1_D5 |
  | key_X | 123 | GPIO3_D3 |
  | key_A | 124 | GPIO3_D4 |
  | key_B | 127 | GPIO3_D7 |

  Há dois conjuntos de direcionais e ABXY (`up…`/`key_*` e `abs_*`); pode ser direcional + segundo jogo de botões, ou variantes de placa. O botão de liga/desliga não aparece como GPIO com nome; deve ser o KEY_WAKEUP.
- **Códigos que o RetroArch recebe** (testados): UP 103, LEFT 105, RIGHT 106, DOWN 108, A 290, B 289, X 291, Y 288, SELECT 296, START 297.
  - Mapa Android: `rk29-keypad.kl` (em `keylayouts.txt`).
- **“Twin USB JoysticK” 0810:0001** (event2 e event3)
  - Está no usb20_host (porta 2-1, full speed) e aparece como dois gamepads HID de 12 botões, com 4 eixos + hat e **force feedback (FF_RUMBLE)**.
  - É um adaptador estilo “twin” embutido ou ligado à porta host; mapa em `Vendor_0810_Product_0001.kl`.
  - Falta confirmar: se é interno e quais controles físicos ele lê (talvez os analógicos, ou a vibração).
- **`rk_headsetdet`** (event1): detecta o fone pelo GPIO0_D5; switch `h2w`.

## 7. Áudio

- Codec **RK616** (I2C4 0x50) por I2S1, card `RK_RK616_TINY`, PCM `rk616-hifi` e `rk616-voice` (playback + capture).
- SPDIF (`ROCKCHIP-SPDIF`, só saída).
- O amplificador e o mute provavelmente são GPIOs do RK616/board file (não estão expostos). Fone detectado pelo GPIO0_D5.

## 8. Armazenamento

- **Cartão SD:** é o único armazenamento. Ele fica no controlador SDMMC do SoC (IRQ 55 `mmc0`) e é lido pelo **`rk30xxnand_ko`** no modo “SD como flash” da Rockchip, que o apresenta como `mtdblock0..10` (rk29xxnand).
  - Por isso não existe `/dev/mmcblk0` no Android.
  - No Linux mainline, o cartão apareceria como mmcblk normal (dw_mmc).
- **SDIO:** `rk29_sdmmc.1` (0x10218000) está livre (era do Wi-Fi) e ficou desligado (ios power off).

## 9. USB

- **OTG** (0x10180000, IRQ 48): modo device com gadget Android.
  - Funções: mtp, adb, mass_storage, accessory, rndis, ptp, acm.
  - IDs: 2207:0010 (mass_storage,adb) e 2207:0011 (mtp,adb).
- **Host** (0x101c0000, IRQ 49, `host20_hcd`, 480 Mb/s): nele está o 0810:0001. Não sei se existe porta host externa.
- **OTG como host (testes de 16/12/2026 com um dongle Wi-Fi RTL8188CUS):**
  - `force_usb_mode=1` põe o controlador em host, e HPRT0 mostra a porta energizada (PrtPwr=1).
  - Pino de 5 V do OTG no código da Rockchip: **GPIO2_D7** (registrador de dados em 0x2003e000, bit 31). O kernel não o liga em host; ligado à mão, o dongle continuou sem aparecer.
  - Com um adaptador hub alimentado pela entrada PD, a porta continuou sem detectar conexão. HPRT0 deu 0x1c00: linhas D+ e D- as duas em 1, sem conexão.
  - Conclusão provisória: a porta USB-C não funciona como host com essa placa e esse kernel. Pode ser o circuito da placa ou o PHY, que continua configurado como device.
- **Código do kernel:** a árvore da Radxa (`radxa/linux-rockchip`, branch `radxa-stable-3.0`, 3.0.36) tem o mesmo board file `board-rk3188-ds1006h.c` e o `rk3188_ds1006h_android-4.4_defconfig`. É a referência da placa do M27, mas a placa do M27 é uma variante: GPIOs diferentes nos botões.

## 10. Energia, bateria e LEDs

- `rk30-battery` usa o ADC: divisor 100k/100k, `gBatVol=4140`. Design 3600–4120 mV. Fontes `ac`, `usb`, `battery` (capacidade e tensão disponíveis).
- **I2C**
  - i2c-0 0x59: `twi0`, driver **`Scdic`** (desconhecido; possivelmente um chip de autenticação ou segurança da fabricante).
  - i2c-4 0x50: RK616.
  - Os outros barramentos estão vazios. Não há PMIC no I2C; os reguladores aparecem como `dummy`, então as tensões são fixas ou controladas por GPIO/PWM.
- **LEDs:** o driver `leds-gpio` está registrado, mas sem LEDs em `/sys/class/leds`, e `/proc/leds` não existe.
- **LEDs dos analógicos (mapeado em 19/12/2026):** controlados pelo **GPIO 169** (GPIO0_B1), já exportado
  pelo kernel como saída: `/sys/class/gpio/gpio169/value` (root, 644). Achado no GameTemplate (`com.emu`):
  os métodos `readled()`/`writeled(int)` da classe `GameTemplate` leem e escrevem esse arquivo (e tentam
  `/proc/leds` e `/sys/class/gpio_sw/normal_led/data`, que não existem aqui); o motor nativo guarda a
  escolha em `/sdcard/.ledstate` (1 byte). É **uma linha só, liga/desliga**: não há outro GPIO, PWM ou
  controlador de LED exposto, então a cor não é controlável por software (deve ser fixa ou feita por um
  LED RGB com ciclo próprio). No boot o valor é 0. O launcher 0.13.0 grava 1/0 em START › Sistema ›
  LEDs dos analógicos e reaplica a escolha ao abrir. Falta confirmar olhando o aparelho qual valor acende.
- **Vibração:** existe o driver `timed-gpio`, mas não há `timed_output`. A vibração, se existir, é pelo FF do gamepad USB.
- **RTC:** nenhum em `/sys/class/rtc`.
- **Watchdog:** `rk29-wdt`.

## 11. Para um port Linux

**O que já existe no Linux mainline**
- `rk3188.dtsi` / `rk3xxx.dtsi`: CPU, GIC, timers, UART, I2C, SPI, PWM, SARADC, GPIO/pinctrl, dw_mmc, USB dwc2 (OTG e host), I2S, DMA PL330 e watchdog.
  - Placas de referência para copiar: `rk3188-radxarock.dts`, `rk3188-bqedison2qc.dts` (tablet, com tela).
- **GPU:** **Lima** (Mali-400 MP4) no Mesa. Basta para GLES2 e para o RetroArch em KMS/DRM.
- **Vídeo:** o driver `rockchip-drm` tem VOP para RK3066, mas o **LCDC do RK3188 tem suporte parcial**. Esse é o ponto mais trabalhoso: pode exigir patch, ou começar com simplefb usando o framebuffer que o U-Boot deixar.
- **Áudio:** não há driver mainline do **RK616** (codec, LVDS e HDMI). Seria preciso portar o driver do kernel 3.0, ou usar só HDMI ou nenhum áudio no começo.
- **Botões:** `gpio-keys` (tabela acima) + `adc-joystick` ou `adc-keys` para o analógico no SARADC. O gamepad 0810:0001 funciona com `hid-generic`.
- **Bateria:** `generic-adc-battery` / `adc-battery-helper` no SARADC.
- **Backlight:** `pwm-backlight`. Falta descobrir qual PWM é (provavelmente PWM0 ou PWM3), com a curva da seção 5.
- **Boot:** o U-Boot mainline suporta RK3188 (o SPL é limitado: o RK3188 só carrega 32 KB do idbloader no começo). Também dá para gravar U-Boot ou kernel no formato `KRNL`/parameter da Rockchip e manter o loader de fábrica.

**O que ainda precisa ser descoberto**
1. **UART de debug:** achar os pads na placa R10-V2.3 (TX/RX da UART2, 115200). Sem isso, o primeiro boot é às cegas.
2. **Painel:** os timings exatos, se é RGB ou LVDS (via RK616), os GPIOs de enable/reset do painel e o canal PWM do backlight. Pode ser lido dos registradores do LCDC1/RK616 ou desmontando `board-rk3188-ds1006h.c` no Image.
3. **Mapa completo de GPIOs:** confirmar a dedução IRQ→GPIO. O `debugfs/gpio` vem vazio neste kernel, então o caminho é desmontar o board file.
4. **RK616:** endereços, clock (MCLK) e os GPIOs de reset e do amplificador de áudio.
5. **Twin USB Joystick:** o que ele lê, e se alimenta os analógicos ou a vibração.
6. **Chip `Scdic`** no i2c-0 0x59: função e se é necessário.
7. **LED da frente:** os LEDs dos analógicos são o GPIO 169 (ver seção 10); confirmar se 1 = aceso.
8. **Tensões:** sem PMIC, conferir se o CPU a 1,4 GHz exige trocar a tensão por GPIO/PWM (DVFS).
