package br.m27.launcher;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Uma coleção: um arquivo /sdcard/M27Launcher/colecoes/NOME.txt com uma linha "SISTEMA/arquivo"
 * por jogo (pasta de /sdcard/roms). Linhas vazias ou começando com # são ignoradas.
 * Também serve de filtro: a união de todas as coleções (sem nome) filtra Sistemas.
 */
final class Collection {

    /** null na união de todas as coleções. */
    final String name;
    final File file;
    /** Linhas de comentário do começo do arquivo, preservadas ao salvar. */
    final List<String> header = new ArrayList<String>();
    /** "SISTEMA/arquivo" na ordem do arquivo. */
    final List<String> lines = new ArrayList<String>();
    private final Set<String> keys = new HashSet<String>();

    Collection(String name, File file) {
        this.name = name;
        this.file = file;
    }

    static String key(String folder, String file) {
        return folder.toUpperCase(Locale.US) + "/" + file;
    }

    /** Linha "PASTA/arquivo" de um jogo, com a pasta real do cartão. */
    static String line(Library.Game g) {
        File f = new File(g.path);
        return f.getParentFile().getName() + "/" + f.getName();
    }

    static String keyOf(String line) {
        int slash = line.indexOf('/');
        return key(line.substring(0, slash), line.substring(slash + 1));
    }

    void addLine(String line) {
        if (line.indexOf('/') <= 0) return;
        if (keys.add(keyOf(line))) lines.add(line);
    }

    boolean removeLine(String line) {
        String k = keyOf(line);
        if (!keys.remove(k)) return false;
        for (int i = 0; i < lines.size(); i++) {
            if (keyOf(lines.get(i)).equals(k)) {
                lines.remove(i);
                break;
            }
        }
        return true;
    }

    boolean contains(String folder, String file) {
        return keys.contains(key(folder, file));
    }

    boolean contains(Library.Game g) {
        return keys.contains(keyOf(line(g)));
    }

    int size() {
        return keys.size();
    }
}
