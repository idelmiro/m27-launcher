package br.m27.launcher;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * As coleções do usuário, uma por arquivo em /sdcard/M27Launcher/colecoes/.
 * O antigo M27Launcher/colecao.txt é importado como "Minha coleção" (e renomeado para .migrado).
 * Coleções apagadas vão para colecoes/.apagadas/, nunca somem de vez.
 */
final class CollectionStore {

    private static final String TAG = "M27Colecoes";
    static final String BASE = "/sdcard/M27Launcher";
    static final File DIR = new File(BASE + "/colecoes");
    static final File OLD = new File(BASE + "/colecao.txt");
    static final String FIRST = "Minha coleção";
    static final int MAX_NAME = 30;

    private final List<Collection> list = new ArrayList<Collection>();
    /** Coleções fixadas no topo, na ordem em que foram fixadas (colecoes/.fixadas.txt, um nome por linha). */
    private final List<String> pinned = new ArrayList<String>();
    private static final File PINS = new File(DIR, ".fixadas.txt");
    private Collection union = new Collection(null, null);

    /** Lê tudo de novo do cartão. Chamado fora da thread da interface. */
    synchronized void load() {
        DIR.mkdirs();
        DIR.setReadable(true, false);
        DIR.setWritable(true, false);
        DIR.setExecutable(true, false);
        migrate();
        readPins();
        list.clear();
        File[] files = DIR.listFiles();
        if (files != null) {
            for (File f : files) {
                String n = f.getName();
                if (!f.isFile() || n.startsWith(".") || !n.toLowerCase(Locale.US).endsWith(".txt")) continue;
                Collection c = new Collection(n.substring(0, n.length() - 4), f);
                read(c);
                list.add(c);
            }
        }
        sort();
        rebuildUnion();
    }

    private void migrate() {
        if (!OLD.isFile()) return;
        Collection c = new Collection(FIRST, new File(DIR, FIRST + ".txt"));
        Collection old = new Collection(FIRST, OLD);
        read(old);
        c.header.addAll(old.header);
        for (String l : old.lines) c.addLine(l);
        if (save(c)) {
            File done = new File(BASE + "/colecao.txt.migrado");
            done.delete();
            if (!OLD.renameTo(done)) OLD.delete();
        }
    }

    private static void read(Collection c) {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(c.file), "UTF-8"));
            String line;
            boolean top = true;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("﻿")) line = line.substring(1);
                if (line.startsWith("#")) {
                    if (top) c.header.add(line);
                    continue;
                }
                if (line.length() == 0) continue;
                top = false;
                c.addLine(line);
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "falha lendo " + c.file, e);
        }
    }

    private static boolean save(Collection c) {
        File tmp = new File(c.file.getPath() + ".tmp");
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
            if (c.header.isEmpty()) {
                w.write("# Coleção \"" + c.name + "\" do M27 Launcher.\n");
                w.write("# Uma linha por jogo: SISTEMA/arquivo (pasta de /sdcard/roms). Linhas com # são ignoradas.\n");
            } else {
                for (String h : c.header) w.write(h + "\n");
            }
            for (String l : c.lines) w.write(l + "\n");
            w.close();
            if (!tmp.renameTo(c.file)) {
                c.file.delete();
                if (!tmp.renameTo(c.file)) return false;
            }
            c.file.setReadable(true, false);
            c.file.setWritable(true, false);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "falha salvando " + c.file, e);
            tmp.delete();
            return false;
        }
    }

    private void sort() {
        final Collator col = Collator.getInstance(new Locale("pt", "BR"));
        col.setStrength(Collator.PRIMARY);
        java.util.Collections.sort(list, new Comparator<Collection>() {
            @Override
            public int compare(Collection a, Collection b) {
                int pa = pinIndex(a.name), pb = pinIndex(b.name);
                if (pa >= 0 || pb >= 0) {
                    if (pa < 0) return 1;
                    if (pb < 0) return -1;
                    return pa - pb;
                }
                return col.compare(a.name, b.name);
            }
        });
    }

    private int pinIndex(String name) {
        for (int i = 0; i < pinned.size(); i++) if (pinned.get(i).equalsIgnoreCase(name)) return i;
        return -1;
    }

    private void readPins() {
        pinned.clear();
        try {
            if (!PINS.isFile()) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(PINS), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.length() > 0 && !line.startsWith("#") && pinIndex(line) < 0) pinned.add(line);
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "falha lendo " + PINS, e);
        }
    }

    private void savePins() {
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(PINS), "UTF-8");
            w.write("# Coleções fixadas no topo da aba Coleções, nesta ordem. Uma por linha.\n");
            for (String n : pinned) w.write(n + "\n");
            w.close();
            PINS.setReadable(true, false);
            PINS.setWritable(true, false);
        } catch (Exception e) {
            Log.w(TAG, "falha salvando " + PINS, e);
        }
    }

    synchronized boolean isPinned(Collection c) {
        return pinIndex(c.name) >= 0;
    }

    /** Sobe (d = -1) ou desce (d = 1) uma coleção fixada na ordem. */
    synchronized void movePin(Collection c, int d) {
        int i = pinIndex(c.name), j = i + d;
        if (i < 0 || j < 0 || j >= pinned.size()) return;
        String t = pinned.get(i);
        pinned.set(i, pinned.get(j));
        pinned.set(j, t);
        savePins();
        sort();
    }

    /** Fixa no topo (no fim das já fixadas) ou desafixa. Devolve se ficou fixada. */
    synchronized boolean togglePin(Collection c) {
        int i = pinIndex(c.name);
        if (i >= 0) pinned.remove(i);
        else pinned.add(c.name);
        savePins();
        sort();
        return i < 0;
    }

    private void rebuildUnion() {
        Collection u = new Collection(null, null);
        for (Collection c : list) for (String l : c.lines) u.addLine(l);
        union = u;
    }

    synchronized List<Collection> all() {
        return new ArrayList<Collection>(list);
    }

    /** Todas as coleções juntas (filtro "Mostrar: Coleções"). */
    synchronized Collection union() {
        return union;
    }

    synchronized boolean isEmpty() {
        return list.isEmpty();
    }

    /** Tira caracteres que não podem ir no nome de um arquivo. Devolve "" se não sobrar nada. */
    static String clean(String name) {
        String n = name.replaceAll("[/\\\\:*?\"<>|\\x00-\\x1f]", "").replaceAll("\\s+", " ").trim();
        while (n.startsWith(".")) n = n.substring(1).trim();
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).trim();
        return n;
    }

    synchronized Collection find(String name) {
        for (Collection c : list) if (c.name.equalsIgnoreCase(name)) return c;
        return null;
    }

    /** Cria uma coleção vazia. null se o nome for inválido ou já existir. */
    synchronized Collection create(String rawName) {
        String n = clean(rawName);
        if (n.length() == 0 || find(n) != null) return null;
        Collection c = new Collection(n, new File(DIR, n + ".txt"));
        if (!save(c)) return null;
        list.add(c);
        sort();
        return c;
    }

    /** Renomeia; devolve a coleção nova ou null. */
    synchronized Collection rename(Collection c, String rawName) {
        String n = clean(rawName);
        if (n.length() == 0) return null;
        Collection other = find(n);
        if (other != null && other != c) return null;
        Collection r = new Collection(n, new File(DIR, n + ".txt"));
        r.header.addAll(c.header);
        for (String l : c.lines) r.addLine(l);
        // Atualiza o nome que aparece no comentário gerado por nós.
        for (int i = 0; i < r.header.size(); i++) {
            if (r.header.get(i).startsWith("# Coleção \"")) r.header.set(i, "# Coleção \"" + n + "\" do M27 Launcher.");
        }
        if (!save(r)) return null;
        if (!r.file.equals(c.file)) c.file.delete();
        int pi = pinIndex(c.name);
        if (pi >= 0) {
            pinned.set(pi, n);
            savePins();
        }
        list.remove(c);
        list.add(r);
        sort();
        return r;
    }

    /** Move o arquivo para colecoes/.apagadas/ (dá para recuperar pelo PC). */
    synchronized boolean delete(Collection c) {
        File trash = new File(DIR, ".apagadas");
        trash.mkdirs();
        trash.setReadable(true, false);
        trash.setWritable(true, false);
        trash.setExecutable(true, false);
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new java.util.Date());
        boolean ok = c.file.renameTo(new File(trash, c.name + " " + stamp + ".txt")) || c.file.delete();
        if (ok) {
            list.remove(c);
            int pi = pinIndex(c.name);
            if (pi >= 0) {
                pinned.remove(pi);
                savePins();
            }
            rebuildUnion();
        }
        return ok;
    }

    synchronized boolean add(Collection c, Library.Game g) {
        String l = Collection.line(g);
        if (c.contains(g)) return true;
        c.addLine(l);
        if (!save(c)) {
            c.removeLine(l);
            return false;
        }
        union.addLine(l);
        return true;
    }

    synchronized boolean remove(Collection c, Library.Game g) {
        String l = Collection.line(g);
        if (!c.removeLine(l)) return true;
        if (!save(c)) {
            c.addLine(l);
            return false;
        }
        rebuildUnion();
        return true;
    }
}
