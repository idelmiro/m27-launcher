/* devmem mínimo: lê ou escreve um registrador de 32 bits.
 * Uso: devmem END            lê
 *      devmem END VALOR      escreve
 *      devmem END VALOR MASK só muda os bits de MASK */
#include <stdio.h>
#include <stdlib.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/mman.h>
int main(int c, char **v) {
    if (c < 2) { fprintf(stderr, "uso: devmem end [valor]\n"); return 1; }
    unsigned long a = strtoul(v[1], 0, 0), pg = a & ~0xfffUL;
    int fd = open("/dev/mem", O_RDWR | O_SYNC); if (fd < 0) { perror("/dev/mem"); return 1; }
    volatile unsigned *p = mmap(0, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, fd, pg);
    if (p == MAP_FAILED) { perror("mmap"); return 1; }
    volatile unsigned *r = p + ((a - pg) >> 2);
    if (c > 3) { unsigned m = strtoul(v[3], 0, 0); *r = (*r & ~m) | (strtoul(v[2], 0, 0) & m); }
    else if (c > 2) *r = strtoul(v[2], 0, 0);
    printf("0x%08x\n", *r); return 0;
}
