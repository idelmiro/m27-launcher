package br.m27.launcher;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Configuração própria do RetroArch embutido (com.emu, RetroArch 1.19), montada a cada jogo a partir
 * da config de fábrica (/system/res/zip.cfg ou psxzip.cfg) com os ajustes do M27 Launcher por cima.
 * A config de fábrica nunca é alterada.
 *
 * O cartão é ext4 sem FUSE: o RetroArch (outro usuário) só lê o que for legível por todos. Por isso
 * pastas e arquivos daqui são abertos para todos; o que o RetroArch grava (estados) é liberado pelo
 * ajudante de boot (/system/etc/install-recovery.sh, ver tools/m27-ajudante.sh).
 */
final class RetroConfig {

    private static final String TAG = "M27Retro";
    static final File DIR = new File(Store.DIR, "retroarch");
    static final File STATES = new File(Store.DIR, "estados");
    private static final File THEME = new File(DIR, "m27-rgui.cfg");

    private RetroConfig() {}

    /** Gera a config para este jogo e devolve o caminho. */
    static String prepare(String baseCfg, boolean autoLoad, boolean autoSave, boolean claro, int width,
                          int slot, boolean atalhos) {
        openUp(Store.DIR);
        DIR.mkdirs();
        STATES.mkdirs();
        openUp(DIR);
        openUp(STATES);
        writeTheme(claro);

        Map<String, String> o = new LinkedHashMap<String, String>();
        o.put("savestate_directory", STATES.getPath());
        o.put("savestates_in_content_dir", "false");
        o.put("sort_savestates_enable", "false");
        o.put("sort_savestates_by_content_enable", "false");
        o.put("savestate_thumbnail_enable", "true");
        o.put("savestate_file_compression", "false");
        o.put("savestate_max_keep", "0");
        o.put("savestate_auto_save", autoSave ? "true" : "false");
        o.put("savestate_auto_load", autoLoad ? "true" : "false");
        o.put("config_save_on_exit", "false");
        o.put("user_language", "7");                       // português do Brasil
        o.put("menu_driver", "rgui");                      // visual simples, como no RetroPC
        o.put("rgui_menu_color_theme", "0");               // 0 = tema personalizado (arquivo abaixo)
        o.put("rgui_menu_theme_preset", THEME.getPath());
        o.put("rgui_inline_thumbnails", "true");
        // O jogo usa sempre o espaço de trabalho (WORK), que começa com uma cópia do save mais novo:
        // "Load State" carrega o mais novo e "Save State" grava nele; o launcher copia cada save
        // gravado ali para um espaço novo (ver archiveWork). O índice automático do RetroArch não
        // serve aqui: ele procura os saves na pasta da ROM, recomeça do 1 e sobrescreve.
        o.put("state_slot", String.valueOf(slot));
        o.put("savestate_auto_index", "false");
        if (atalhos) {
            // SELECT vira a tecla de atalho (um toque rápido ainda chega ao jogo). O menu passa a ser
            // um atalho SELECT + START: como combinação, ele falha se o SELECT for apertado antes.
            o.put("input_enable_hotkey_btn", "296");        // SELECT
            o.put("input_menu_toggle_btn", "297");          // + START: menu
            o.put("input_menu_toggle_gamepad_combo", "0");
            o.put("input_state_slot_decrease_btn", "nul");
            o.put("input_state_slot_increase_btn", "nul");
            o.put("input_load_state_btn", "294");           // + L2: carregar o último
            o.put("input_save_state_btn", "295");           // + R2: salvar num espaço novo
            o.put("input_hold_fast_forward_btn", "291");    // + X segurado: avanço rápido
        } else {
            o.put("input_menu_toggle_gamepad_combo", "4");  // SELECT + START abre o menu
        }
        o.put("notification_show_save_state", "true");
        o.put("quit_press_twice", "false");
        // Proporção do console ocupando a altura toda, sem esticar para os lados. Índice 23 é
        // "Personalizado" (viewport abaixo) e 22 é "Do core" neste RetroArch (testado no aparelho).
        o.put("video_scale_integer", "false");
        o.put("video_force_aspect", "true");
        o.put("video_aspect_ratio_auto", "false");
        if (width > 0) {
            o.put("aspect_ratio_index", "23");
            o.put("custom_viewport_width", String.valueOf(width));
            o.put("custom_viewport_height", "600");
            o.put("custom_viewport_x", String.valueOf((1024 - width) / 2));
            o.put("custom_viewport_y", "0");
        } else {
            o.put("aspect_ratio_index", "22");
        }

        String name = new File(baseCfg).getName();
        File out = new File(DIR, name);
        StringBuilder sb = new StringBuilder();
        sb.append("# Gerado pelo M27 Launcher a partir de ").append(baseCfg).append('\n');
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(baseCfg), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                int eq = line.indexOf('=');
                String key = eq > 0 ? line.substring(0, eq).trim() : null;
                if (key != null && o.containsKey(key)) continue;
                sb.append(line).append('\n');
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "sem config de fábrica " + baseCfg, e);
        }
        for (Map.Entry<String, String> e : o.entrySet()) {
            sb.append(e.getKey()).append(" = \"").append(e.getValue()).append("\"\n");
        }
        write(out, sb.toString());
        return out.getPath();
    }

    /** Cores do menu do RetroArch iguais às do launcher (formato 0xAARRGGBB). */
    private static void writeTheme(boolean claro) {
        String bg = claro ? "0xF0F3F1EC" : "0xF0151719";
        String bg2 = claro ? "0xF0E4E1D9" : "0xF0202327";
        String text = claro ? "0xFF1D1F21" : "0xFFECEBE6";
        String dim = claro ? "0xFF55595D" : "0xFF9A9EA1";
        String acc = claro ? "0xFF8A5A14" : "0xFFD9A45B";
        write(THEME, "rgui_entry_normal_color = \"" + dim + "\"\n"
                + "rgui_entry_hover_color = \"" + text + "\"\n"
                + "rgui_title_color = \"" + acc + "\"\n"
                + "rgui_bg_dark_color = \"" + bg + "\"\n"
                + "rgui_bg_light_color = \"" + bg + "\"\n"
                + "rgui_border_dark_color = \"" + bg2 + "\"\n"
                + "rgui_border_light_color = \"" + bg2 + "\"\n"
                + "rgui_shadow_color = \"0x00000000\"\n"
                + "rgui_particle_color = \"" + bg2 + "\"\n");
    }

    // ---------------------------------------------------------------- estados

    /** Nome-base do estado: nome do arquivo do jogo sem a extensão (padrão do RetroArch). */
    /** Nome do arquivo sem a extensão, como o RetroArch nomeia os estados. */
    static String base(String romPath) {
        String n = new File(romPath).getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    /**
     * Este RetroArch (com.emu) ignora savestate_directory: grava em /data/data/com.emu/roms/SISTEMA/.
     * O ajudante root troca essa pasta por um link para M27Launcher/estados, então os estados
     * ficam em estados/SISTEMA/ (a pasta da rom relativa a /sdcard/roms).
     */
    static File stateDir(String romPath) {
        String parent = new File(romPath).getParent();
        if (parent == null) return STATES;
        for (String root : new String[]{"/sdcard/roms/", "/mnt/internal_sd/roms/", "/storage/sdcard0/roms/"}) {
            if (parent.startsWith(root)) return new File(STATES, parent.substring(root.length()));
        }
        return new File(STATES, new File(parent).getName());
    }

    /** slot 0 = automático (.state.auto); 1..8 = .state1 .. .state8. */
    /**
     * Estado de um jogo. O RetroArch de fábrica grava em /data/data/com.emu/roms/SISTEMA (link para
     * M27Launcher/estados) para os jogos que ele conhece e na pasta da própria ROM para os outros
     * (como os da lista nova). Procura nos dois; para um estado novo, usa o lugar onde o jogo já
     * tem estados.
     */
    static File stateFile(String romPath, int slot) {
        String n = stateName(romPath, slot);
        File inStates = new File(stateDir(romPath), n);
        if (inStates.isFile()) return inStates;
        File parent = new File(romPath).getParentFile();
        if (parent == null) return inStates;
        File inRom = new File(parent, n);
        if (inRom.isFile()) return inRom;
        String[] names = parent.list();
        String prefix = base(romPath) + ".state";
        if (names != null) for (String x : names) if (x.startsWith(prefix)) return inRom;
        return inStates;
    }

    private static String stateName(String romPath, int slot) {
        String b = base(romPath);
        return slot == 0 ? b + ".state.auto" : b + ".state" + slot;
    }

    static File thumbFile(String romPath, int slot) {
        return new File(stateFile(romPath, slot).getPath() + ".png");
    }

    /** Espaços (1, 2, 3...) que o jogo tem, do maior (o mais novo) para o menor. */
    static java.util.List<Integer> slots(String romPath) {
        java.util.TreeSet<Integer> set = new java.util.TreeSet<Integer>(java.util.Collections.<Integer>reverseOrder());
        String prefix = base(romPath) + ".state";
        File parent = new File(romPath).getParentFile();
        for (File dir : new File[]{stateDir(romPath), parent}) {
            String[] names = dir == null ? null : dir.list();
            if (names == null) continue;
            for (String n : names) {
                if (!n.startsWith(prefix)) continue;
                String rest = n.substring(prefix.length());
                if (rest.length() == 0 || rest.length() > 6) continue;
                boolean digits = true;
                for (int i = 0; i < rest.length(); i++) if (!Character.isDigit(rest.charAt(i))) digits = false;
                if (!digits) continue;
                int v = Integer.parseInt(rest);
                if (v > 0 && v != WORK) set.add(v);
            }
        }
        return new java.util.ArrayList<Integer>(set);
    }

    /** Espaço que o RetroArch usa durante o jogo; não aparece em Salvos. */
    static final int WORK = 999;

    /**
     * O espaço de trabalho fica nos dois lugares onde este RetroArch pode gravar: a pasta de estados
     * (o normal) e a pasta da ROM (jogos que ele não conhece).
     */
    static File[] workFiles(String romPath) {
        File parent = new File(romPath).getParentFile();
        File a = new File(stateDir(romPath), stateName(romPath, WORK));
        if (parent == null) return new File[]{a};
        return new File[]{a, new File(parent, stateName(romPath, WORK))};
    }

    private static String q(File f) {
        return "'" + f.getPath().replace("'", "'\\''") + "'";
    }

    private static File png(File state) {
        return new File(state.getPath() + ".png");
    }

    /** Cópia como root (o RetroArch grava os estados só para ele, até o ajudante liberar). */
    private static boolean rootCopy(File src, File dst) {
        return GameLauncher.su("cat " + q(src) + " > " + q(dst) + " && chmod 666 " + q(dst));
    }

    /**
     * Antes de abrir o jogo: o espaço de trabalho recebe uma cópia do save mais novo (ou fica vazio).
     * Um save de uma sessão anterior que não chegou a ser copiado é guardado antes.
     */
    static synchronized void prepareWork(String romPath) {
        archiveWork(romPath);
        removeWork(romPath);
        int last = lastSlot(romPath);
        if (last <= 0) return;
        stateDir(romPath).mkdirs();
        File src = stateFile(romPath, last), spng = thumbFile(romPath, last);
        for (File w : workFiles(romPath)) {
            rootCopy(src, w);
            if (spng.isFile()) rootCopy(spng, png(w));
        }
    }

    private static void removeWork(String romPath) {
        StringBuilder cmd = new StringBuilder("rm -f");
        for (File w : workFiles(romPath)) cmd.append(' ').append(q(w)).append(' ').append(q(png(w)));
        GameLauncher.su(cmd.toString());
    }

    /**
     * Se o espaço de trabalho tem um save novo (diferente do save mais novo), copia para o espaço
     * seguinte ao maior que existe e devolve o número dele; senão devolve 0. Nada é sobrescrito.
     */
    static synchronized int archiveWork(String romPath) {
        File work = null;
        for (File w : workFiles(romPath)) {
            if (w.exists() && (work == null || w.lastModified() > work.lastModified())) work = w;
        }
        if (work == null) return 0;
        int last = lastSlot(romPath);
        if (last > 0 && GameLauncher.su("busybox cmp -s " + q(work) + " " + q(stateFile(romPath, last)))) return 0;
        int n = last + 1;
        File dir = stateDir(romPath);
        dir.mkdirs();
        File dst = new File(dir, stateName(romPath, n));
        if (!rootCopy(work, dst)) return 0;
        if (png(work).exists()) rootCopy(png(work), png(dst));
        return n;
    }

    /** Ao voltar do jogo: guarda o que faltou e apaga o espaço de trabalho. */
    static synchronized void finishWork(String romPath) {
        archiveWork(romPath);
        removeWork(romPath);
    }

    /** O maior espaço do jogo (onde está o save mais novo), ou 0 se não tem nenhum. */
    static int lastSlot(String romPath) {
        java.util.List<Integer> l = slots(romPath);
        return l.isEmpty() ? 0 : l.get(0);
    }

    static boolean hasAuto(String romPath) {
        return stateFile(romPath, 0).isFile();
    }

    /** Copia o espaço N para o estado automático, para o RetroArch abrir já nele. */
    static boolean useSlot(String romPath, int slot) {
        File src = stateFile(romPath, slot);
        if (!src.isFile()) return false;
        File auto = stateFile(romPath, 0);
        if (auto.isFile()) {
            File bak = new File(auto.getPath() + ".anterior");
            bak.delete();
            auto.renameTo(bak);
        }
        GameLauncher.copyFile(src, auto);
        openUp(auto);
        return auto.isFile();
    }

    /**
     * Estados de jogos cuja ROM não está mais no cartão vão para estados/.orfaos/SISTEMA/
     * (nada é apagado; dá para devolver pelo PC se a ROM voltar).
     */
    static int moveOrphans() {
        int moved = 0;
        File[] systems = STATES.listFiles();
        if (systems == null) return 0;
        java.util.regex.Pattern suf = java.util.regex.Pattern.compile("^(.*)\\.state(\\d+|\\.auto)?(\\.anterior)?(\\.png)?$");
        for (File sys : systems) {
            if (!sys.isDirectory() || sys.getName().startsWith(".")) continue;
            File roms = new File("/sdcard/roms", sys.getName());
            java.util.Set<String> bases = new java.util.HashSet<String>();
            String[] names = roms.list();
            // Pasta sumida ou vazia (cartão ainda montando?): não mexe em nada deste sistema.
            if (names == null || names.length == 0) continue;
            for (String n : names) bases.add(base(n));
            File[] files = sys.listFiles();
            if (files == null) continue;
            for (File f : files) {
                java.util.regex.Matcher m = suf.matcher(f.getName());
                if (!f.isFile() || !m.matches() || bases.contains(m.group(1))) continue;
                File dest = new File(STATES, ".orfaos/" + sys.getName());
                dest.mkdirs();
                if (f.renameTo(new File(dest, f.getName()))) moved++;
            }
        }
        return moved;
    }

    static boolean deleteSlot(String romPath, int slot) {
        boolean a = stateFile(romPath, slot).delete();
        thumbFile(romPath, slot).delete();
        PcFiles.forget(stateFile(romPath, slot), thumbFile(romPath, slot));
        return a;
    }

    // ---------------------------------------------------------------- arquivos

    static void openUp(File f) {
        if (!f.exists()) return;
        f.setReadable(true, false);
        f.setWritable(true, false);
        if (f.isDirectory()) f.setExecutable(true, false);
    }

    private static void write(File f, String s) {
        try {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(f);
            out.write(s.getBytes("UTF-8"));
            out.close();
            openUp(f);
        } catch (Exception e) {
            Log.w(TAG, "falha gravando " + f, e);
        }
    }
}
