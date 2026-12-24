package br.m27.launcher;

import android.content.Context;
import android.os.Build;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Linhas da tela "Informações do sistema" do menu START. */
final class SysInfo {

    private SysInfo() {}

    static List<String[]> lines(Context ctx, int battery, boolean charging, int games, int systems) {
        List<String[]> out = new ArrayList<String[]>();
        out.add(row("M27 Launcher", Diagnostics.version(ctx)));
        out.add(row("Sistema", "Android " + Build.VERSION.RELEASE + " · kernel " + System.getProperty("os.version", "?")));
        out.add(row("Processador", cpu()));
        out.add(row("Memória", memory()));
        out.add(row("Armazenamento", storage()));
        out.add(row("Temperatura", temperature()));
        out.add(row("Bateria", battery < 0 ? "?" : battery + "%" + (charging ? " · carregando" : "")));
        out.add(row("Jogos", games + " jogos em " + systems + " consoles"));
        out.add(row("Tempo ligado", duration(SystemClock.elapsedRealtime())));
        out.add(row("ADB pela USB", Diagnostics.adbdPid() + " · USB " + Diagnostics.read("/sys/class/android_usb/android0/state").toLowerCase(Locale.ROOT)));
        return out;
    }

    private static String[] row(String a, String b) {
        return new String[]{a, b};
    }

    private static String cpu() {
        String hw = null;
        try {
            BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("Hardware")) hw = line.substring(line.indexOf(':') + 1).trim();
            }
            r.close();
        } catch (Exception ignored) {
        }
        int n = Runtime.getRuntime().availableProcessors();
        return (hw != null ? hw : "?") + " · " + n + (n == 1 ? " núcleo" : " núcleos");
    }

    private static String memory() {
        long total = -1, free = 0;
        try {
            BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\\s+");
                if (p.length < 2) continue;
                long kb = Long.parseLong(p[1]);
                if (p[0].equals("MemTotal:")) total = kb;
                else if (p[0].equals("MemFree:") || p[0].equals("Cached:") || p[0].equals("Buffers:")) free += kb;
            }
            r.close();
        } catch (Exception ignored) {
        }
        if (total <= 0) return "?";
        return (total - free) / 1024 + " MB em uso de " + total / 1024 + " MB";
    }

    private static String storage() {
        try {
            StatFs fs = new StatFs("/sdcard");
            long bs = fs.getBlockSize();
            long free = fs.getAvailableBlocks() * bs, total = fs.getBlockCount() * bs;
            return gb(free) + " livres de " + gb(total);
        } catch (Exception e) {
            return "?";
        }
    }

    private static String gb(long b) {
        return String.format(Locale.ROOT, "%.1f GB", b / 1e9).replace('.', ',');
    }

    private static String temperature() {
        float max = -1;
        File[] zones = new File("/sys/class/thermal").listFiles();
        if (zones != null) {
            for (File z : zones) {
                try {
                    float t = Float.parseFloat(Diagnostics.read(z.getPath() + "/temp"));
                    if (t > 1000) t /= 1000f;
                    if (t > max) max = t;
                } catch (Exception ignored) {
                }
            }
        }
        return max < 0 ? "sem sensor" : String.format(Locale.ROOT, "%.0f °C", max);
    }

    static String duration(long ms) {
        long min = ms / 60000;
        if (min < 60) return min + " min";
        return min / 60 + " h " + String.format(Locale.ROOT, "%02d", min % 60) + " min";
    }
}
