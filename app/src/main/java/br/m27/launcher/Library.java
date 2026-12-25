package br.m27.launcher;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Varre as pastas de ROMs e monta a lista de sistemas e jogos. */
final class Library {

    /** Onde procurar a pasta roms. Repetições (links para o mesmo lugar) são ignoradas. */
    static List<File> roots() {
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        String[] candidates = {
                "/sdcard/roms",
                "/mnt/internal_sd/roms",
                android.os.Environment.getExternalStorageDirectory().getPath() + "/roms",
                "/storage/sdcard0/roms",
                "/mnt/external_sd/roms",
                "/mnt/usb_storage/roms",
        };
        for (String c : candidates) {
            File f = new File(c);
            String key;
            try {
                key = f.getCanonicalPath();
            } catch (Exception e) {
                key = f.getAbsolutePath();
            }
            if (seen.add(key)) out.add(f);
        }
        return out;
    }

    /** Resumo do que foi encontrado em cada caminho, para mostrar quando a lista vem vazia. */
    static volatile String lastDiagnostics = "";

    /** Extensões que nunca são jogos. */
    private static final Set<String> IGNORE = new HashSet<String>(Arrays.asList(
            "db", "txt", "png", "jpg", "jpeg", "gif", "bmp", "xml", "json", "ini", "cfg",
            "cht", "srm", "sav", "state", "dat", "nfo", "pdf", "sh", "lpl", "log",
            "fs", "nv", "hi", "flash", "tcxs", "sub",
            // estados e saves que o RetroArch grava junto da ROM
            "auto", "anterior", "bsz", "rtc", "eep", "mpk"));

    static final class Game {
        final String path;
        final String name;
        final String system;

        Game(String path, String name, String system) {
            this.path = path;
            this.name = name;
            this.system = system;
        }
    }

    static final class SystemEntry {
        final Systems.Sys sys;
        final List<File> dirs = new ArrayList<File>();
        int count;

        SystemEntry(Systems.Sys sys) {
            this.sys = sys;
        }
    }

    /** Sistemas com pelo menos um jogo, em ordem alfabética do nome. */
    /** filtro null = todos os jogos; senão só os da coleção. */
    static List<SystemEntry> scanSystems(Collection filtro) {
        Map<String, SystemEntry> found = new LinkedHashMap<String, SystemEntry>();
        StringBuilder diag = new StringBuilder();
        for (File root : roots()) {
            File[] dirs = root.listFiles();
            if (diag.length() > 0) diag.append("   ");
            diag.append(root.getPath()).append(": ");
            if (!root.exists()) diag.append(L.t("não existe"));
            else if (!root.canRead()) diag.append(L.t("sem permissão"));
            else if (dirs == null) diag.append(L.t("ilegível"));
            else diag.append(L.f("%d pastas", dirs.length));
            if (dirs == null) continue;
            for (File dir : dirs) {
                if (!dir.isDirectory()) continue;
                Systems.Sys sys = Systems.forFolder(dir.getName());
                if (sys == null) continue;
                int n = countGames(dir, filtro);
                if (n == 0) continue;
                SystemEntry e = found.get(sys.folder);
                if (e == null) {
                    e = new SystemEntry(sys);
                    found.put(sys.folder, e);
                }
                e.dirs.add(dir);
                e.count += n;
            }
        }
        lastDiagnostics = diag.toString();
        List<SystemEntry> out = new ArrayList<SystemEntry>(found.values());
        Collections.sort(out, new Comparator<SystemEntry>() {
            @Override
            public int compare(SystemEntry a, SystemEntry b) {
                return a.sys.label.compareToIgnoreCase(b.sys.label);
            }
        });
        return out;
    }

    static List<Game> listGames(SystemEntry e, Collection filtro) {
        List<Game> out = new ArrayList<Game>();
        for (File dir : e.dirs) {
            File[] files = dir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (isGame(f) && (filtro == null || filtro.contains(dir.getName(), f.getName()))) out.add(new Game(f.getAbsolutePath(), displayName(f.getName()), e.sys.folder));
            }
        }
        Collections.sort(out, new Comparator<Game>() {
            @Override
            public int compare(Game a, Game b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private static int countGames(File dir, Collection filtro) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) {
            if (isGame(f) && (filtro == null || filtro.contains(dir.getName(), f.getName()))) n++;
        }
        return n;
    }

    private static boolean isGame(File f) {
        String name = f.getName();
        if (name.startsWith(".") || !f.isFile()) return false;
        int dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        String ext = name.substring(dot + 1).toLowerCase(Locale.US);
        // .state1, .state2... são estados salvos.
        if (IGNORE.contains(ext) || ext.matches("state\\d+")) return false;
        // BIOS dos cores de arcade ficam junto das ROMs, mas não são jogos.
        String low = name.toLowerCase(Locale.US);
        if (low.equals("neogeo.zip") || low.equals("pgm.zip")) return false;
        // Jogo de CD em vários arquivos (.cue + .bin/.img/.ccd): só o .cue aparece na lista.
        if (ext.equals("bin") || ext.equals("img") || ext.equals("ccd")) {
            File cue = new File(f.getParentFile(), name.substring(0, dot) + ".cue");
            if (cue.isFile()) return false;
        }
        return true;
    }

    /** Nome do arquivo sem extensão. */
    static String displayName(String file) {
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
    }

    private Library() {}
}
