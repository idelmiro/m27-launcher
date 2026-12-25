package br.m27.launcher;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Diagnóstico de USB/ADB/Wi-Fi e as ações da aba Ajustes.
 *
 * Canal pelo cartão (sem cabo nem rede):
 *  - a cada volta ao launcher grava /sdcard/M27Launcher/diag.txt;
 *  - se existir /sdcard/M27Launcher/cmd.sh, roda com su, grava cmd.log e renomeia para cmd.sh.feito;
 *  - se existir /sdcard/M27Launcher/wifi.txt (linhas ssid=... e senha=...), cadastra a rede e apaga o arquivo.
 */
final class Diagnostics {

    private static final String TAG = "M27Diag";
    static final String OTG = "/sys/bus/platform/drivers/usb20_otg";
    private static final File DIR = Store.DIR;

    private Diagnostics() {}

    // ---------------------------------------------------------------- leitura

    static String prop(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method get = c.getMethod("get", String.class);
            String v = (String) get.invoke(null, key);
            return v == null || v.length() == 0 ? "-" : v;
        } catch (Exception e) {
            return "?";
        }
    }

    static String read(String path) {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(path)));
            String s = r.readLine();
            r.close();
            return s == null ? "" : s.trim();
        } catch (Exception e) {
            return new File(path).exists() ? "(sem permissão)" : "(não existe)";
        }
    }

    static String otgMode() {
        String v = read(OTG + "/force_usb_mode");
        if ("0".equals(v)) return "0 (automático)";
        if ("1".equals(v)) return "1 (forçado host)";
        if ("2".equals(v)) return "2 (forçado device)";
        return v;
    }

    static String wifiState(Context ctx) {
        try {
            return wifiStateUnsafe(ctx);
        } catch (Throwable t) {
            return "erro: " + t;
        }
    }

    private static String wifiStateUnsafe(Context ctx) {
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return "sem serviço de Wi-Fi";
        switch (wm.getWifiState()) {
            case WifiManager.WIFI_STATE_ENABLED: return "ligado";
            case WifiManager.WIFI_STATE_ENABLING: return "ligando…";
            case WifiManager.WIFI_STATE_DISABLED: return "desligado";
            case WifiManager.WIFI_STATE_DISABLING: return "desligando…";
            default: return "desconhecido (sem chip?)";
        }
    }

    static String wifiIp(Context ctx) {
        try {
            return wifiIpUnsafe(ctx);
        } catch (Throwable t) {
            return "erro: " + t;
        }
    }

    private static String wifiIpUnsafe(Context ctx) {
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return "-";
        WifiInfo info = wm.getConnectionInfo();
        if (info == null || info.getIpAddress() == 0) return "sem IP";
        int ip = info.getIpAddress();
        return (ip & 0xff) + "." + (ip >> 8 & 0xff) + "." + (ip >> 16 & 0xff) + "." + (ip >> 24 & 0xff)
                + "  (" + info.getSSID() + ")";
    }

    /** Linhas {rótulo, valor} mostradas na aba Ajustes. */
    static List<String[]> info(Context ctx) {
        List<String[]> out = new ArrayList<String[]>();
        out.add(new String[]{"adbd (init)", prop("init.svc.adbd")});
        out.add(new String[]{"adbd (processo)", adbdPid()});
        out.add(new String[]{"adbd em /system/xbin", new File("/system/xbin/adbd").exists() ? "existe" : "não existe (init não consegue iniciar)"});
        out.add(new String[]{"sys.usb.config", prop("sys.usb.config")});
        out.add(new String[]{"sys.usb.state", prop("sys.usb.state")});
        out.add(new String[]{"persist.sys.usb.config", prop("persist.sys.usb.config")});
        out.add(new String[]{"ADB por rede (porta)", prop("service.adb.tcp.port")});
        out.add(new String[]{"USB OTG force_usb_mode", otgMode()});
        out.add(new String[]{"USB OTG vbus_status", read(OTG + "/vbus_status")});
        out.add(new String[]{"USB OTG dwc_otg_conn_en", read(OTG + "/dwc_otg_conn_en")});
        out.add(new String[]{"android_usb state", read("/sys/class/android_usb/android0/state")});
        out.add(new String[]{"Wi-Fi", wifiState(ctx)});
        out.add(new String[]{"Wi-Fi IP", wifiIp(ctx)});
        out.add(new String[]{"wlan0", new File("/sys/class/net/wlan0").exists() ? "existe" : "não existe"});
        out.add(new String[]{"Chip Wi-Fi (rkwifi)", read("/sys/class/rkwifi/chip")});
        return out;
    }

    // ---------------------------------------------------------------- ações

    /** PID do adbd, procurando em /proc (não precisa de root). */
    static String adbdPid() {
        File[] procs = new File("/proc").listFiles();
        if (procs == null) return "?";
        for (File f : procs) {
            String n = f.getName();
            if (n.length() == 0 || !Character.isDigit(n.charAt(0))) continue;
            String cmd = read(f.getPath() + "/cmdline");
            if (cmd.endsWith("adbd") || cmd.contains("adbd\u0000")) return L.f("rodando (pid %s)", n);
        }
        return L.t("parado");
    }

    /** Última saída de root(), para mostrar no aviso. */
    static volatile String lastRootOut = "";

    /**
     * Roda um comando como root. O su deste Android (AOSP 4.4 da Rockchip) não entende "-c":
     * o jeito certo é "su 0 /system/bin/sh -c CMD". Se falhar, tenta o formato "su -c CMD".
     * Devolve o código de saída; a saída (com erros) fica em lastRootOut.
     */
    static int root(String cmd) {
        String[][] forms = {
                {"su", "0", "/system/bin/sh", "-c", cmd},
                {"su", "-c", cmd},
        };
        int rc = -1;
        StringBuilder all = new StringBuilder();
        for (String[] form : forms) {
            StringBuilder sb = new StringBuilder();
            try {
                Process p = new ProcessBuilder(form).redirectErrorStream(true).start();
                p.getOutputStream().close();
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
                rc = p.waitFor();
            } catch (Exception e) {
                sb.append("(su falhou: ").append(e).append(")\n");
                rc = -1;
            }
            all.append("[").append(form[0]).append(' ').append(form[1]).append("… rc=").append(rc).append("]\n").append(sb);
            String o = sb.toString();
            if (rc == 0 && !o.contains("su: exec failed") && !o.contains("not allowed")) break;
        }
        lastRootOut = all.toString();
        return rc;
    }

    /** Força o OTG: 0 automático, 1 host, 2 device. */
    static boolean setOtgMode(int mode) {
        return root("echo " + mode + " > " + OTG + "/force_usb_mode; cat " + OTG + "/force_usb_mode") == 0;
    }

    /**
     * Conecta ao PC: o init.rc manda iniciar /system/xbin/adbd, que não existe neste sistema;
     * o adbd verdadeiro está no ramdisk em /sbin/adbd. Inicia esse, liga a conexão USB do
     * controlador (dwc_otg_conn_en=1, que o sistema deixa em 0) e põe a USB em modo device.
     */
    static boolean connectUsb() {
        return root("if ! ps | grep -q '[a]dbd'; then /sbin/adbd </dev/null >/dev/null 2>&1 & fi\n"
                + "sleep 1\n"
                + "echo 2 > " + OTG + "/force_usb_mode\n"
                + "echo 1 > " + OTG + "/dwc_otg_conn_en\n"
                + "sleep 1\n"
                + "ps | grep '[a]dbd'; echo conn_en=$(cat " + OTG + "/dwc_otg_conn_en) state=$(cat /sys/class/android_usb/android0/state)") == 0;
    }

    static boolean disconnectUsb() {
        return root("echo 0 > " + OTG + "/dwc_otg_conn_en; echo 0 > " + OTG + "/force_usb_mode") == 0;
    }

    static boolean setWifi(Context ctx, boolean on) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return wm != null && wm.setWifiEnabled(on);
        } catch (Throwable t) {
            Log.w(TAG, "setWifiEnabled", t);
            return false;
        }
    }

    // ---------------------------------------------------------------- canal pelo cartão

    /** Grava diag.txt e trata cmd.sh e wifi.txt. Chamar fora da thread de interface. */
    static void cardChannel(Context ctx) {
        DIR.mkdirs();
        try {
            applyWifiFile(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "wifi.txt", t);
        }
        try {
            runCmdScript();
        } catch (Throwable t) {
            Log.w(TAG, "cmd.sh", t);
        }
        try {
            dump(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "diag.txt", t);
        }
    }

    /** Acrescenta texto a um arquivo em /sdcard/M27Launcher, com data. */
    static void appendLog(String name, String text) {
        try {
            DIR.mkdirs();
            FileOutputStream out = new FileOutputStream(new File(DIR, name), true);
            out.write(("\n== " + new Date() + "\n" + text).getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    /** Registra em crash.txt um erro tratado (o launcher continua aberto). */
    static void logError(Context ctx, String where, Throwable e) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            e.printStackTrace(new java.io.PrintWriter(sw));
            DIR.mkdirs();
            FileOutputStream out = new FileOutputStream(new File(DIR, "crash.txt"), true);
            out.write(("\n== " + new Date() + " versão " + version(ctx) + " tratado em " + where + "\n"
                    + sw).getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    /** Grava a pilha de qualquer erro não tratado em /sdcard/M27Launcher/crash.txt. */
    static void installCrashLogger(final Context ctx) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread th, Throwable e) {
                try {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    DIR.mkdirs();
                    FileOutputStream out = new FileOutputStream(new File(DIR, "crash.txt"), true);
                    out.write(("\n== " + new Date() + " versão " + version(ctx) + " thread " + th.getName() + "\n"
                            + sw).getBytes("UTF-8"));
                    out.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(th, e);
            }
        });
    }

    private static void dump(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("M27 Launcher ").append(version(ctx)).append(" - ")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append('\n');
        for (String[] l : info(ctx)) sb.append(l[0]).append(": ").append(l[1]).append('\n');
        sb.append("\n== su: id\n").append(suOut("id"));
        sb.append("\n== getprop (usb/adb/wifi)\n").append(suOut("getprop | grep -iE 'usb|adb|wifi|wlan'"));
        sb.append("\n== otg sysfs\n").append(suOut("for f in " + OTG + "/*; do echo \"$f: $(cat $f 2>&1)\"; done"));
        sb.append("\n== android_usb\n").append(suOut(
                "cd /sys/class/android_usb/android0 && for f in enable functions state idVendor idProduct; do echo \"$f: $(cat $f)\"; done"));
        sb.append("\n== adbd\n").append(suOut("ls -l /sbin/adbd /system/xbin/adbd /dev/android_adb; ps | grep '[a]dbd'"));
        sb.append("\n== redes\n").append(suOut("netcfg; ls /sys/class/net"));
        sb.append("\n== dmesg (usb/otg/wifi)\n").append(suOut("dmesg | grep -iE 'usb|otg|vbus|wlan|wifi|sdio' | busybox tail -n 80"));
        sb.append("\n== logcat (erros recentes)\n").append(suOut("logcat -d -t 200 *:W | busybox tail -n 120"));
        write(new File(DIR, "diag.txt"), sb.toString());
    }

    private static void runCmdScript() {
        File cmd = new File(DIR, "cmd.sh");
        if (!cmd.isFile()) return;
        File done = new File(DIR, "cmd.sh.feito");
        done.delete();
        if (!cmd.renameTo(done)) return;  // renomeia antes, para nunca rodar duas vezes
        String out = suOut("/system/bin/sh '" + done.getPath() + "'");
        write(new File(DIR, "cmd.log"), out);
    }

    private static void applyWifiFile(Context ctx) {
        File f = new File(DIR, "wifi.txt");
        if (!f.isFile()) return;
        String ssid = null, senha = null;
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("ssid=")) ssid = line.substring(5);
                else if (line.startsWith("senha=")) senha = line.substring(6);
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "falha lendo wifi.txt", e);
        }
        // O arquivo tem a senha em texto: apaga depois de ler, dê certo ou não.
        f.delete();
        if (ssid == null || ssid.length() == 0) return;
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return;
        wm.setWifiEnabled(true);
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = "\"" + ssid + "\"";
        if (senha == null || senha.length() == 0) {
            c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
        } else {
            c.preSharedKey = "\"" + senha + "\"";
        }
        // Espera o Wi-Fi ligar (até ~10 s) antes de cadastrar.
        for (int i = 0; i < 20 && wm.getWifiState() != WifiManager.WIFI_STATE_ENABLED; i++) {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
            }
        }
        int id = wm.addNetwork(c);
        boolean ok = id >= 0 && wm.enableNetwork(id, true) && wm.saveConfiguration();
        write(new File(DIR, "wifi.log"), "rede " + ssid + ": " + (ok ? "cadastrada" : "falhou (id " + id + ")") + "\n");
    }

    static String version(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    static String suOut(String cmd) {
        root(cmd);
        return lastRootOut;
    }

    private static void write(File f, String s) {
        try {
            FileOutputStream out = new FileOutputStream(f);
            out.write(s.getBytes("UTF-8"));
            out.close();
        } catch (Exception e) {
            Log.w(TAG, "falha gravando " + f, e);
        }
    }
}
