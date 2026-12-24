// SPDX-License-Identifier: GPL-2.0-only
/*
 * M27: funções que os drivers de Wi-Fi USB da Rockchip (8192cu, 8188eu, 8723au, mt7601)
 * esperam encontrar no kernel. O kernel de fábrica do M27 foi compilado sem Wi-Fi e não as tem.
 * Aqui elas não fazem nada: a porta USB-C é posta em modo host à parte (force_usb_mode).
 */
#include <linux/module.h>
#include <linux/kernel.h>

void wifi_usb_init(void)
{
	printk(KERN_INFO "m27_wifi_stub: wifi_usb_init\n");
}
EXPORT_SYMBOL(wifi_usb_init);

int wifi_activate_usb(void)
{
	printk(KERN_INFO "m27_wifi_stub: wifi_activate_usb\n");
	return 0;
}
EXPORT_SYMBOL(wifi_activate_usb);

int wifi_deactivate_usb(void)
{
	printk(KERN_INFO "m27_wifi_stub: wifi_deactivate_usb\n");
	return 0;
}
EXPORT_SYMBOL(wifi_deactivate_usb);

MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("M27: funcoes de energia do Wi-Fi USB (vazias)");
