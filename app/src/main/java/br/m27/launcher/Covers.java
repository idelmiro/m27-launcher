package br.m27.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.View;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Capas dos jogos. Para roms/SISTEMA/Nome do jogo.ext procura, nesta ordem:
 *   roms/SISTEMA/.capas/Nome do jogo.png|.jpg   capas que o usuário põe (ou o tools/capas.py baixa)
 *   roms/SISTEMA/images/Nome do jogo.png|.jpg   imagens que vieram de fábrica (telas dos jogos)
 *   a imagem do estado salvo mais recente do jogo (para os que não têm capa)
 * A imagem é lida fora da thread da interface e reduzida para caber no quadro.
 *
 * Artes do Início Destaque (o tools/fundos.py baixa do LaunchBox):
 *   roms/SISTEMA/.fundos/Nome do jogo.jpg   arte de fundo (1024x600)
 *   roms/SISTEMA/.logos/Nome do jogo.png    logo com transparência
 */
final class Covers {

    private static final String[] DIRS = {".capas", "images"};
    private static final String[] EXTS = {".png", ".jpg", ".jpeg"};
    private static final int MAX_SIDE = 400;

    private final View owner;
    /** Duas threads de fundo: a navegação nunca espera uma capa. */
    private static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(10 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getRowBytes() * b.getHeight();
        }
    };
    /** Caminho do jogo -> arquivo da capa ("" = não tem). */
    private final Map<String, String> found = new HashMap<String, String>();
    private final Set<String> loading = new HashSet<String>();

    Covers(View owner) {
        this.owner = owner;
    }

    /** Arquivo da capa ou null. */
    static File find(Library.Game g) {
        File rom = new File(g.path);
        File dir = rom.getParentFile();
        String base = Library.displayName(rom.getName());
        for (String d : DIRS) {
            for (String e : EXTS) {
                File f = new File(dir, d + "/" + base + e);
                if (f.isFile()) return f;
            }
        }
        return stateShot(g.path);
    }

    /**
     * Sem capa: a imagem do estado salvo, se houver: a do automático (gravado ao sair do jogo),
     * senão a do espaço de número maior. Não usa a data dos arquivos: sem relógio com bateria,
     * a hora do console não é confiável.
     */
    static File stateShot(String romPath) {
        File auto = RetroConfig.thumbFile(romPath, 0);
        if (auto.isFile() && auto.canRead()) return auto;
        for (int slot : RetroConfig.slots(romPath)) {
            File t = RetroConfig.thumbFile(romPath, slot);
            if (t.isFile() && t.canRead()) return t;
        }
        return null;
    }

    /** A capa já carregada, ou null (e começa a carregar em segundo plano). */
    synchronized Bitmap get(final Library.Game g) {
        String file = found.get(g.path);
        if (file != null && file.length() == 0) return null;
        if (file != null) {
            Bitmap b = cache.get(file);
            if (b != null) return b;
        }
        if (loading.contains(g.path)) return null;
        loading.add(g.path);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                File f = find(g);
                Bitmap b = f == null ? null : decode(f);
                synchronized (Covers.this) {
                    loading.remove(g.path);
                    found.put(g.path, f == null || b == null ? "" : f.getPath());
                    if (b != null) cache.put(f.getPath(), b);
                }
                owner.postInvalidate();
            }
        });
        return null;
    }

    /** Esquece o que sabe (capas novas copiadas pelo PC). */
    synchronized void clear() {
        found.clear();
        cache.evictAll();
        artFound.clear();
        art.evictAll();
    }

    static final int FUNDO = 0, LOGO = 1;
    private static final String[] ART_DIR = {".fundos", ".logos"};
    private static final String[][] ART_EXT = {{".jpg", ".png"}, {".png"}};
    /** Fundos e logos: poucos de cada vez (são grandes). */
    private final LruCache<String, Bitmap> art = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getRowBytes() * b.getHeight();
        }
    };
    private final Map<String, String> artFound = new HashMap<String, String>();
    private final Set<String> artLoading = new HashSet<String>();

    static File artFile(Library.Game g, int kind) {
        File rom = new File(g.path);
        String base = Library.displayName(rom.getName());
        for (String e : ART_EXT[kind]) {
            File f = new File(rom.getParentFile(), ART_DIR[kind] + "/" + base + e);
            if (f.isFile()) return f;
        }
        return null;
    }

    /** O fundo ou o logo do jogo, já carregado; null se não tem ou se ainda está carregando. */
    synchronized Bitmap art(final Library.Game g, final int kind) {
        final String key = kind + ":" + g.path;
        String file = artFound.get(key);
        if (file != null && file.length() == 0) return null;
        if (file != null) {
            Bitmap b = art.get(key);
            if (b != null) return b;
        }
        if (artLoading.contains(key)) return null;
        artLoading.add(key);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                File f = artFile(g, kind);
                Bitmap b = null;
                if (f != null) {
                    try {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        // Fundo pela metade (512x300 basta atrás do texto escurecido); logo inteiro.
                        o.inSampleSize = kind == FUNDO ? 2 : 1;
                        o.inPreferredConfig = kind == FUNDO ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
                        b = BitmapFactory.decodeFile(f.getPath(), o);
                    } catch (Throwable t) {
                        b = null;
                    }
                }
                synchronized (Covers.this) {
                    artLoading.remove(key);
                    artFound.put(key, b == null ? "" : f.getPath());
                    if (b != null) art.put(key, b);
                }
                if (b != null) owner.postInvalidate();
            }
        });
        return null;
    }

    /** Já se sabe se o jogo tem essa arte? (true = procurou e não tem). */
    synchronized boolean artMissing(Library.Game g, int kind) {
        String file = artFound.get(kind + ":" + g.path);
        return file != null && file.length() == 0;
    }

    private static Bitmap decode(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= MAX_SIDE) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = Bitmap.Config.RGB_565;   // metade da memória, capas não têm transparência
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Throwable t) {
            return null;
        }
    }
}
