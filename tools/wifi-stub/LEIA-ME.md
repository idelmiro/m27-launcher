# wifi-stub (experimento)

Teste de dongle Wi-Fi USB no M27; não faz parte do launcher e não funcionou
(ver a seção 9 de `docs/hardware-m27.md`). Só o fonte está aqui, sem binários.

- `m27_wifi_stub.c`: módulo do kernel, **GPL-2.0** (à parte do resto do projeto, que é GPL-3.0),
  por ser ligado ao kernel Linux 3.0.36. Texto da licença: https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt
- `devmem.c`: lê e escreve um registrador de 32 bits.

Para compilar é preciso um compilador cruzado ARM e a árvore do kernel 3.0.36 da Rockchip já preparada
(por exemplo `radxa/linux-rockchip`, branch `radxa-stable-3.0`):

```sh
make -C /caminho/do/kernel M=$PWD ARCH=arm CROSS_COMPILE=arm-linux-gnueabihf- modules
arm-linux-gnueabihf-gcc -static -O2 -o devmem devmem.c
```
