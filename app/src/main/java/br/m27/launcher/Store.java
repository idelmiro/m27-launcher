package br.m27.launcher;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Histórico e favoritos, guardados em JSON em /sdcard/M27Launcher/. */
final class Store {

    private static final String TAG = "M27Store";
    static final File DIR = new File("/sdcard/M27Launcher");
    private static final File HISTORY = new File(DIR, "history.json");
    private static final File FAVORITES = new File(DIR, "favorites.json");
    private static final File KNOWN = new File(DIR, "jogos.json");
    private static final File TIMES = new File(DIR, "tempo.json");
    private static final File PLAYING = new File(DIR, "jogando.json");
    private static final int MAX_HISTORY = 30;
    /** Sessões maiores que isso são ignoradas (console esquecido ligado). */
    private static final long MAX_SESSION = 12L * 3600 * 1000;

    private final List<Library.Game> history = new ArrayList<Library.Game>();
    private final List<Library.Game> favorites = new ArrayList<Library.Game>();
    /** Todo jogo já aberto (para achar o jogo de cada estado salvo). */
    private final List<Library.Game> known = new ArrayList<Library.Game>();
    /** caminho -> {tempo total em ms, última vez em ms} */
    private final java.util.Map<String, long[]> times = new java.util.HashMap<String, long[]>();

    /** Lê os JSON e descarta jogos cujo arquivo sumiu (chamar ao voltar para o launcher). */
    void load() {
        read(HISTORY, history);
        read(FAVORITES, favorites);
        read(KNOWN, known);
        readTimes();
        dropMissing(history);
        dropMissing(favorites);
    }

    List<Library.Game> history() {
        return history;
    }

    List<Library.Game> favorites() {
        return favorites;
    }

    void addHistory(Library.Game g) {
        removeByPath(history, g.path);
        history.add(0, g);
        while (history.size() > MAX_HISTORY) history.remove(history.size() - 1);
        write(HISTORY, history);
        removeByPath(known, g.path);
        known.add(g);
        write(KNOWN, known);
    }

    List<Library.Game> known() {
        return known;
    }

    /** Some do Início (o jogo continua na biblioteca). */
    void removeHistory(String path) {
        removeByPath(history, path);
        write(HISTORY, history);
    }

    // ---------------------------------------------------------------- tempo de jogo

    /** Marca o início de uma sessão; fechada em closeSession() quando o launcher volta. */
    void startSession(Library.Game g) {
        try {
            JSONObject o = new JSONObject();
            o.put("path", g.path);
            // Duração pelo relógio desde o boot: o console não tem relógio com bateria, a hora do
            // sistema pode mudar (ou voltar) a cada boot, mas o tempo desde o boot é real.
            o.put("inicio", System.currentTimeMillis());
            o.put("boot", android.os.SystemClock.elapsedRealtime());
            writeText(PLAYING, o.toString());
        } catch (Exception e) {
            Log.w(TAG, "falha marcando sessão", e);
        }
    }

    void closeSession() {
        if (!PLAYING.isFile()) return;
        readTimes();
        try {
            JSONObject o = new JSONObject(readText(PLAYING));
            String path = o.getString("path");
            long boot = o.optLong("boot", -1), nowBoot = android.os.SystemClock.elapsedRealtime();
            // Sessão de antes de um reinício (o tempo desde o boot recomeçou): não dá para medir.
            long d = boot >= 0 && nowBoot >= boot ? nowBoot - boot : 0;
            long[] t = times.get(path);
            if (t == null) t = new long[]{0, 0};
            if (d > 0 && d < MAX_SESSION) t[0] += d;
            // "Jogado por último" é um número de ordem, não uma hora (a hora não é confiável sem
            // relógio com bateria). Continua maior que os valores antigos, então a ordem se mantém.
            long seq = 0;
            for (long[] v : times.values()) seq = Math.max(seq, v[1]);
            t[1] = seq + 1;
            times.put(path, t);
            JSONObject all = new JSONObject();
            for (java.util.Map.Entry<String, long[]> e : times.entrySet()) {
                JSONArray a = new JSONArray();
                a.put(e.getValue()[0]);
                a.put(e.getValue()[1]);
                all.put(e.getKey(), a);
            }
            writeText(TIMES, all.toString(1));
        } catch (Exception e) {
            Log.w(TAG, "falha fechando sessão", e);
        }
        PLAYING.delete();
    }

    /** {total ms, ordem da última vez (maior = mais recente)} ou null se nunca jogado. */
    long[] playTime(String path) {
        return times.get(path);
    }

    private void readTimes() {
        times.clear();
        if (!TIMES.isFile()) return;
        try {
            JSONObject all = new JSONObject(readText(TIMES));
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONArray a = all.getJSONArray(k);
                times.put(k, new long[]{a.getLong(0), a.getLong(1)});
            }
        } catch (Exception e) {
            Log.w(TAG, "falha lendo tempos", e);
        }
    }

    private static String readText(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) buf.write(b, 0, n);
        in.close();
        return buf.toString("UTF-8");
    }

    private static void writeText(File f, String s) throws Exception {
        DIR.mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        out.write(s.getBytes("UTF-8"));
        out.getFD().sync();
        out.close();
        if (!tmp.renameTo(f)) Log.w(TAG, "falha renomeando " + tmp);
    }

    boolean isFavorite(String path) {
        for (Library.Game g : favorites) if (g.path.equals(path)) return true;
        return false;
    }

    /** Liga ou desliga o favorito; devolve o novo estado. */
    boolean toggleFavorite(Library.Game g) {
        boolean now;
        if (isFavorite(g.path)) {
            removeByPath(favorites, g.path);
            now = false;
        } else {
            favorites.add(g);
            now = true;
        }
        write(FAVORITES, favorites);
        return now;
    }

    private static void dropMissing(List<Library.Game> list) {
        Iterator<Library.Game> it = list.iterator();
        while (it.hasNext()) if (!new File(it.next().path).isFile()) it.remove();
    }

    private static void removeByPath(List<Library.Game> list, String path) {
        Iterator<Library.Game> it = list.iterator();
        while (it.hasNext()) if (it.next().path.equals(path)) it.remove();
    }

    private static void read(File f, List<Library.Game> into) {
        into.clear();
        if (!f.isFile()) return;
        try {
            InputStream in = new FileInputStream(f);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) buf.write(b, 0, n);
            in.close();
            JSONArray arr = new JSONArray(buf.toString("UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                into.add(new Library.Game(o.getString("path"), o.getString("name"), o.getString("system")));
            }
        } catch (Exception e) {
            Log.w(TAG, "falha lendo " + f, e);
        }
    }

    private static void write(File f, List<Library.Game> list) {
        try {
            DIR.mkdirs();
            JSONArray arr = new JSONArray();
            for (Library.Game g : list) {
                JSONObject o = new JSONObject();
                o.put("path", g.path);
                o.put("name", g.name);
                o.put("system", g.system);
                arr.put(o);
            }
            File tmp = new File(f.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(arr.toString(1).getBytes("UTF-8"));
            out.getFD().sync();
            out.close();
            if (!tmp.renameTo(f)) Log.w(TAG, "falha renomeando " + tmp);
        } catch (Exception e) {
            Log.w(TAG, "falha gravando " + f, e);
        }
    }
}
