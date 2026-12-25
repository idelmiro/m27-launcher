package br.m27.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.FileObserver;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;

import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Aviso por cima do jogo quando o RetroArch salva ("Jogo salvo · espaço N") ou carrega um espaço.
 * O RetroArch embutido não mostra esses avisos, então o launcher observa as pastas onde os estados
 * são gravados enquanto o jogo está aberto. O aviso é um Toast: aparece sobre o jogo sem tirar o
 * foco nem os botões dele.
 */
final class SaveWatcher {

    private static final String TAG = "M27Save";

    /** Cores e fontes do tema atual para o aviso. */
    static final class Style {
        int panel, text, text2, accent;
        Typeface body, bold;
        float radius;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<FileObserver> observers = new ArrayList<FileObserver>();
    private final Map<Integer, Long> lastWrite = new HashMap<Integer, Long>();
    private final Map<Integer, Long> lastRead = new HashMap<Integer, Long>();
    private Pattern pattern;
    private String romPath;
    private final java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private Style style;
    private Toast current;

    SaveWatcher(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.shot = new File(this.ctx.getCacheDir(), "save-tela.raw");
    }

    /** Largura da imagem do jogo na tela (0 = tela toda), para recortar a captura. */
    private int gameWidth;
    /** O RetroArch lê o espaço de trabalho ao abrir o jogo; essa leitura não é um "carregar". */
    private long startedAt;
    private final File shot;

    synchronized void start(Library.Game g, Style st) {
        stop();
        Systems.Sys sys = Systems.forFolder(g.system);
        gameWidth = sys == null ? 0 : sys.width;
        startedAt = SystemClock.uptimeMillis();
        style = st;
        romPath = g.path;
        pattern = Pattern.compile("^" + Pattern.quote(RetroConfig.base(g.path)) + "\\.state" + RetroConfig.WORK + "(\\.png)?$");
        File states = RetroConfig.stateDir(g.path);
        if (!states.isDirectory() && states.mkdirs()) RetroConfig.openUp(states);
        watch(states);
        File parent = new File(g.path).getParentFile();
        if (parent != null && !parent.equals(states)) watch(parent);
    }

    /** O jogo que está sendo observado (null se nenhum). */
    synchronized String romPath() {
        return observers.isEmpty() ? null : romPath;
    }

    synchronized void stop() {
        for (FileObserver o : observers) o.stopWatching();
        observers.clear();
        lastWrite.clear();
        lastRead.clear();
    }

    private void watch(final File dir) {
        if (!dir.isDirectory()) return;
        FileObserver o = new FileObserver(dir.getPath(),
                FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO | FileObserver.CLOSE_NOWRITE) {
            @Override
            public void onEvent(int event, String name) {
                if (name != null) changed(dir, event, name);
            }
        };
        o.startWatching();
        observers.add(o);
    }

    private synchronized void changed(final File dir, int event, String name) {
        Matcher m = pattern == null ? null : pattern.matcher(name);
        if (m == null || !m.matches()) return;
        final String rom = romPath;
        final boolean isPng = m.group(1) != null;
        long now = SystemClock.uptimeMillis();
        Long w = lastWrite.get(0);
        if ((event & (FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO)) != 0) {
            lastWrite.put(0, now);
            if (!isPng) {
                // Captura da tela agora: o RetroArch às vezes grava a miniatura preta (telas paradas).
                worker.execute(new Runnable() {
                    @Override
                    public void run() {
                        shot.delete();
                        // Na hora do save a tela fica preta por um instante; captura um pouco depois.
                        SystemClock.sleep(1200);
                        String p = shot.getPath();
                        // Não há screencap neste sistema: copia a memória de vídeo (como tools/captura.sh).
                        GameLauncher.su("cat /dev/graphics/fb0 > '" + p + "' && chmod 666 '" + p + "'");
                    }
                });
            }
            // O RetroArch grava o estado e depois a miniatura (.png). A cópia para um espaço novo
            // espera a miniatura terminar (ou 3 s, se ela não vier).
            main.removeCallbacks(archiveTask);
            main.postDelayed(archiveTask, isPng ? 300 : 3000);
            return;
        }
        if (isPng) return;
        if ((event & FileObserver.CLOSE_NOWRITE) != 0) {
            // Leitura do espaço de trabalho = carregar (o save mais novo). Leituras logo depois de um
            // save são do próprio launcher copiando.
            if (w != null && now - w < 5000) return;
            if (now - startedAt < 25000) return;
            Long r = lastRead.get(0);
            lastRead.put(0, now);
            if (r != null && now - r < 1500) return;
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    final int n = RetroConfig.lastSlot(rom);
                    final File png = n > 0 ? RetroConfig.thumbFile(rom, n) : null;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            show(L.t("Jogo carregado"), n > 0 ? L.f("Espaço %d", n) : "", png);
                        }
                    });
                }
            });
        }
    }

    private final Runnable archiveTask = new Runnable() {
        @Override
        public void run() {
            final String rom;
            synchronized (SaveWatcher.this) {
                rom = romPath;
            }
            if (rom == null) return;
                    worker.execute(new Runnable() {
                        @Override
                        public void run() {
                            final int n = RetroConfig.archiveWork(rom);
                            synchronized (SaveWatcher.this) {
                                lastWrite.put(0, SystemClock.uptimeMillis());
                            }
                            if (n <= 0) return;
                            final File png = RetroConfig.thumbFile(rom, n);
                            if (!png.isFile() || png.length() < 1000) fixThumb(png);
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    show(L.t("Jogo salvo"), L.f("Espaço %d", n), png);
                                }
                            });
                        }
                    });
        }
    };

    /** Troca uma miniatura preta (ou ausente) pela captura da tela, recortada na área do jogo. */
    private void fixThumb(File png) {
        try {
            Bitmap full = readFrame();
            if (full == null || dark(full)) return;
            int w = full.getWidth(), h = full.getHeight();
            int gw = gameWidth > 0 && gameWidth < w ? gameWidth * w / 1024 : w;
            Bitmap game = Bitmap.createBitmap(full, (w - gw) / 2, 0, gw, h);
            int tw = 320, th = Math.max(1, h * tw / gw);
            Bitmap small = Bitmap.createScaledBitmap(game, tw, th, true);
            java.io.FileOutputStream out = new java.io.FileOutputStream(png);
            small.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            png.setReadable(true, false);
            png.setWritable(true, false);
        } catch (Throwable t) {
            Log.w(TAG, "falha trocando a miniatura " + png, t);
        }
    }

    private static boolean dark(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        for (int y = h / 8; y < h; y += h / 8) {
            for (int x = w / 8; x < w; x += w / 8) {
                int c = b.getPixel(x, y);
                if (((c >> 16) & 0xFF) + ((c >> 8) & 0xFF) + (c & 0xFF) > 60) return false;
            }
        }
        return true;
    }

    /** A tela capturada de /dev/graphics/fb0: 600x1024 em retrato, linha de 608 px, BGRA. */
    private Bitmap readFrame() throws java.io.IOException {
        if (!shot.isFile()) return null;
        final int pw = 600, stride = 608, ph = 1024;
        byte[] d = new byte[stride * 4 * ph];
        java.io.FileInputStream in = new java.io.FileInputStream(shot);
        int got = 0;
        try {
            while (got < d.length) {
                int r = in.read(d, got, d.length - got);
                if (r < 0) break;
                got += r;
            }
        } finally {
            in.close();
        }
        int rows = Math.min(ph, got / (stride * 4));
        if (rows < 100) return null;
        int[] px = new int[pw * rows];
        for (int y = 0; y < rows; y++) {
            int o = y * stride * 4;
            for (int x = 0; x < pw; x++, o += 4) {
                px[y * pw + x] = 0xFF000000 | ((d[o + 2] & 0xFF) << 16) | ((d[o + 1] & 0xFF) << 8) | (d[o] & 0xFF);
            }
        }
        Bitmap portrait = Bitmap.createBitmap(px, pw, rows, Bitmap.Config.ARGB_8888);
        android.graphics.Matrix rot = new android.graphics.Matrix();
        rot.postRotate(-90);
        return Bitmap.createBitmap(portrait, 0, 0, pw, rows, rot, true);
    }

    private void show(String title, String sub, File png) {
        Style st = style;
        if (st == null) return;
        try {
            float d = ctx.getResources().getDisplayMetrics().density;
            LinearLayout box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.HORIZONTAL);
            box.setGravity(Gravity.CENTER_VERTICAL);
            int pad = Math.round(12 * d);
            box.setPadding(pad, pad, pad + Math.round(8 * d), pad);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(st.panel);
            bg.setCornerRadius(st.radius * d);
            bg.setStroke(Math.max(1, Math.round(2 * d)), st.accent);
            box.setBackgroundDrawable(bg);

            Bitmap bmp = null;
            if (png != null && png.isFile()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 2;
                bmp = BitmapFactory.decodeFile(png.getPath(), o);
            }
            if (bmp != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(112 * d), Math.round(76 * d));
                lp.rightMargin = Math.round(14 * d);
                box.addView(iv, lp);
            }
            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView t1 = new TextView(ctx);
            t1.setText(title);
            t1.setTextColor(st.text);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22 * d);
            if (st.bold != null) t1.setTypeface(st.bold);
            else t1.setTypeface(st.body, Typeface.BOLD);
            TextView t2 = new TextView(ctx);
            t2.setText(sub);
            t2.setTextColor(st.accent);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_PX, 18 * d);
            if (st.body != null) t2.setTypeface(st.body);
            col.addView(t1);
            col.addView(t2);
            box.addView(col);

            if (current != null) current.cancel();
            Toast toast = new Toast(ctx);
            toast.setView(box);
            toast.setDuration(Toast.LENGTH_SHORT);
            toast.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, Math.round(24 * d));
            toast.show();
            current = toast;
        } catch (Throwable t) {
            Log.w(TAG, "falha no aviso", t);
        }
    }

}
