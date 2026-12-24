package br.m27.launcher;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Random;

/**
 * Temas visuais do launcher: cores, fontes, forma dos cantos e fundos.
 * Os fundos são desenhados uma vez em Bitmaps (nada é recalculado a cada quadro).
 *
 *   0 Clássico escuro · 1 Clássico claro · 2 NEON//M27 (cyberpunk)
 *   3 LUME (pixel art moderno) · 4 ORBE (sóbrio, de fabricante)
 *
 * Fontes em assets/fonts (Google Fonts, OFL; ver LEIA-ME.txt lá).
 */
final class Theme {
    static final int CLASSICO = 0, CLARO = 1, NEON = 2, LUME = 3, ORBE = 4;
    static final String[] NOMES = {"Clássico escuro", "Clássico claro", "NEON//M27", "LUME", "ORBE"};
    static final int N = NOMES.length;

    /** Cantos: arredondados, cortados em diagonal (NEON), quase retos (LUME). */
    static final int ROUND = 0, CUT = 1, PIXEL = 2;

    final int id;
    int bg, surface, text, text2, accent, rowText, onAccent, panel, selFill, info, scrim;
    int corners = ROUND;
    boolean upper;
    Typeface body, bold;   // bold == null: negrito sintético da fonte normal

    // Fundos pré-renderizados.
    Bitmap neon;                    // 1024x600
    Bitmap lake, cave, camp;        // 256x150, ampliados 4x sem suavizar

    private Theme(int id) {
        this.id = id;
    }

    static Theme load(int id, AssetManager am) {
        Theme t = new Theme(id < 0 || id >= N ? 0 : id);
        switch (t.id) {
            case CLARO:
                t.colors(0xFFF3F1EC, 0xFFE4E1D9, 0xFF1D1F21, 0xFF55595D, 0xFF8A5A14, 0xFF33363A);
                t.onAccent = 0xFFF3F1EC;
                break;
            case NEON:
                t.colors(0xFF07070D, 0xB0141225, 0xFFE8F7FF, 0xFF7F8BA0, 0xFFFF2E88, 0xFFC9D6E6);
                t.onAccent = 0xFF07070D;
                t.panel = 0xF00B0A16;
                t.selFill = 0x40FF2E88;
                t.info = 0xFF19F0FF;
                t.corners = CUT;
                t.upper = true;
                t.body = font(am, "ShareTechMono-Regular.ttf");
                t.bold = font(am, "ChakraPetch-Bold.ttf");
                t.neon = neonBackground();
                break;
            case LUME:
                t.colors(0xFF0C0A1C, 0xD01A1435, 0xFFFFF3E0, 0xFFC7B6D8, 0xFFFFD27A, 0xFFF1DFCB);
                t.onAccent = 0xFF2A1745;
                t.panel = 0xF50F0B1F;
                t.selFill = 0xD01A1333;
                t.info = 0xFFFFB36B;
                t.scrim = 0x50000000;
                t.corners = PIXEL;
                t.body = font(am, "PixelifySans-Regular.ttf");
                t.bold = font(am, "PixelifySans-Bold.ttf");
                t.lake = lake();
                t.cave = cave();
                t.camp = camp();
                break;
            case ORBE:
                t.colors(0xFF16181D, 0xFF23262D, 0xFFF2F3F5, 0xFFB9BEC8, 0xFFFFFFFF, 0xFFDDE0E6);
                t.onAccent = 0xFF16181D;
                t.panel = 0xF5202329;
                t.selFill = 0x26FFFFFF;
                t.info = 0xFFB9BEC8;
                t.body = font(am, "Manrope-SemiBold.ttf");
                t.bold = font(am, "Manrope-ExtraBold.ttf");
                break;
            default:
                t.colors(0xFF151719, 0xFF202327, 0xFFECEBE6, 0xFF9A9EA1, 0xFFD9A45B, 0xFFC9C8C3);
                t.onAccent = 0xFF151719;
        }
        if (t.panel == 0) t.panel = t.bg;
        if (t.selFill == 0) t.selFill = t.surface;
        if (t.info == 0) t.info = t.accent;
        if (t.scrim == 0) t.scrim = 0xB0000000;
        if (t.body == null) t.body = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL);
        return t;
    }

    private void colors(int bg, int surface, int text, int text2, int accent, int rowText) {
        this.bg = bg;
        this.surface = surface;
        this.text = text;
        this.text2 = text2;
        this.accent = accent;
        this.rowText = rowText;
    }

    private static Typeface font(AssetManager am, String name) {
        try {
            return Typeface.createFromAsset(am, "fonts/" + name);
        } catch (Exception e) {
            return null;
        }
    }

    String up(String s) {
        return upper ? s.toUpperCase(java.util.Locale.getDefault()) : s;
    }

    /** Contorno de um painel conforme o tema. */
    void shape(Path p, float l, float t, float r, float b, float rad) {
        p.reset();
        float h = b - t, w = r - l;
        if (corners == CUT && rad >= 4f) {
            float k = Math.min(Math.min(16f, rad), Math.min(h, w) / 2f);
            p.moveTo(l + k, t);
            p.lineTo(r, t);
            p.lineTo(r, b - k);
            p.lineTo(r - k, b);
            p.lineTo(l, b);
            p.lineTo(l, t + k);
            p.close();
            return;
        }
        float rr = corners == PIXEL ? Math.min(rad, 6f) : rad;
        if (corners == ROUND && id == ORBE && rad >= 8f) rr = Math.max(rad, 12f);
        p.addRoundRect(new android.graphics.RectF(l, t, r, b), rr, rr, Path.Direction.CW);
    }

    // ------------------------------------------------------------ NEON//M27

    private static Bitmap neonBackground() {
        Bitmap b = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xFF07070D);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(1000f, 0f, 640f, new int[]{0xFF3A0D3A, 0x803A0D3A, 0x003A0D3A},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 1024, 600, p);
        p.setShader(new RadialGradient(60f, 600f, 420f, 0x3019F0FF, 0x0019F0FF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 1024, 600, p);
        p.setShader(null);

        // Cidade: duas camadas de prédios nos 30% de baixo.
        Random r = new Random(27);
        for (int layer = 0; layer < 2; layer++) {
            float x = -10f;
            Path city = new Path();
            city.moveTo(x, 600f);
            while (x < 1034f) {
                float w = 30f + r.nextInt(60);
                float top = layer == 0 ? 600f - 70f - r.nextInt(110) : 600f - 30f - r.nextInt(80);
                city.lineTo(x, top);
                if (r.nextInt(4) == 0) {   // antena
                    city.lineTo(x + w / 2f - 2f, top);
                    city.lineTo(x + w / 2f - 2f, top - 18f - r.nextInt(20));
                    city.lineTo(x + w / 2f + 2f, top - 18f);
                    city.lineTo(x + w / 2f + 2f, top);
                }
                city.lineTo(x + w, top);
                // janelas acesas
                if (layer == 0) {
                    p.setStyle(Paint.Style.FILL);
                    for (float wy = top + 10f; wy < 590f; wy += 12f) {
                        for (float wx = x + 6f; wx < x + w - 6f; wx += 10f) {
                            if (r.nextInt(9) != 0) continue;
                            p.setColor(r.nextBoolean() ? 0x5519F0FF : 0x55FF2E88);
                            c.drawRect(wx, wy, wx + 4f, wy + 3f, p);
                        }
                    }
                }
                x += w;
            }
            city.lineTo(1034f, 600f);
            city.close();
            p.setStyle(Paint.Style.FILL);
            p.setColor(layer == 0 ? 0x22FF2E88 : 0x40130716);
            c.drawPath(city, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(layer == 0 ? 1.5f : 1f);
            p.setColor(layer == 0 ? 0x8CFF2E88 : 0x4419F0FF);
            c.drawPath(city, p);
        }
        // Linhas de varredura.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x08FFFFFF);
        for (int y = 0; y < 600; y += 2) c.drawRect(0, y, 1024, y + 1, p);
        return b;
    }

    // ------------------------------------------------------------ LUME (pixel art)

    private static void px(Canvas c, Paint p, int color, int x, int y, int w, int h) {
        p.setColor(color);
        c.drawRect(x, y, x + w, y + h, p);
    }

    private static int[] ridge(Random r, int base, int amp, int step) {
        int[] h = new int[256];
        int y = base;
        for (int x = 0; x < 256; x++) {
            if (x % step == 0) y += r.nextInt(2 * amp + 1) - amp;
            y = Math.max(base - 3 * amp, Math.min(base + 3 * amp, y));
            h[x] = y;
        }
        return h;
    }

    private static void fillRidge(Canvas c, Paint p, int[] h, int color, int bottom) {
        p.setColor(color);
        for (int x = 0; x < 256; x++) c.drawRect(x, h[x], x + 1, bottom, p);
    }

    private static void pine(Canvas c, Paint p, int color, int x, int baseY, int height) {
        p.setColor(color);
        for (int i = 0; i < height; i++) {
            int w = 1 + (i * 2 / 3) % (height / 3 + 1) + i / 4;
            c.drawRect(x - w / 2, baseY - height + i, x + w / 2 + 1, baseY - height + i + 1, p);
        }
        c.drawRect(x, baseY, x + 1, baseY + 2, p);
    }

    private static void halo(Canvas c, Paint p, int color, int cx, int cy, int r) {
        for (int k = r; k > 0; k -= 2) {
            int a = (int) (((color >>> 24) & 0xFF) * (1f - (float) k / r) * 0.5f) + 6;
            p.setColor((Math.min(255, a) << 24) | (color & 0xFFFFFF));
            c.drawRect(cx - k, cy - k / 2, cx + k, cy + k / 2, p);
        }
    }

    /** Lago ao entardecer (Início). */
    private static Bitmap lake() {
        Bitmap b = Bitmap.createBitmap(256, 150, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        int[] sky = {0xFF2B1D4F, 0xFF4A2A6B, 0xFF7A3A78, 0xFFB5507A, 0xFFE8795F, 0xFFFFB36B};
        int[] band = {14, 14, 14, 13, 13, 12};
        int y = 0;
        for (int i = 0; i < sky.length; i++) {
            px(c, p, sky[i], 0, y, 256, band[i]);
            y += band[i];
        }
        px(c, p, 0xFFFFB36B, 0, y, 256, 100 - y);
        // Sol com halo.
        halo(c, p, 0xC0FFE3A3, 186, 70, 26);
        p.setColor(0xFFFFE3A3);
        for (int dy = -9; dy <= 9; dy++) {
            int w = (int) Math.sqrt(81 - dy * dy);
            c.drawRect(186 - w, 70 + dy, 186 + w + 1, 70 + dy + 1, p);
        }
        Random r = new Random(7);
        fillRidge(c, p, ridge(r, 70, 2, 6), 0xFF5A2F6E, 100);
        fillRidge(c, p, ridge(r, 80, 2, 5), 0xFF3D2258, 100);
        fillRidge(c, p, ridge(r, 90, 1, 4), 0xFF2A1745, 100);
        // Água.
        for (int wy = 100; wy < 150; wy++) px(c, p, (wy % 2 == 0) ? 0xFF1D1236 : 0xFF22163F, 0, wy, 256, 1);
        // Reflexo do sol.
        for (int k = 0; k < 14; k++) {
            int wy = 102 + k * 3, w = 18 - k + r.nextInt(5);
            px(c, p, k % 2 == 0 ? 0xFFE8795F : 0xFFFFB36B, 186 - w / 2 + r.nextInt(5) - 2, wy, w, 1);
        }
        // Pinheiros nas margens.
        int[] xs = {6, 16, 26, 38, 214, 226, 238, 250};
        for (int i = 0; i < xs.length; i++) pine(c, p, 0xFF120A24, xs[i], 104 + r.nextInt(4), 26 + r.nextInt(16));
        px(c, p, 0xFF120A24, 0, 104, 48, 4);
        px(c, p, 0xFF120A24, 206, 104, 50, 4);
        // Vagalumes.
        for (int i = 0; i < 14; i++) {
            int fx = r.nextInt(256), fy = 60 + r.nextInt(60);
            px(c, p, 0x40FFE87A, fx - 1, fy - 1, 3, 3);
            px(c, p, 0xFFFFE87A, fx, fy, 1, 1);
        }
        return b;
    }

    /** Caverna de cristais (Sistemas e listas). */
    private static Bitmap cave() {
        Bitmap b = Bitmap.createBitmap(256, 150, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        c.drawColor(0xFF0C0A1C);
        Random r = new Random(11);
        int[] roof = ridge(r, 12, 2, 4), floor = ridge(r, 136, 2, 4);
        p.setColor(0xFF17132E);
        for (int x = 0; x < 256; x++) {
            c.drawRect(x, 0, x + 1, roof[x], p);
            c.drawRect(x, floor[x], x + 1, 150, p);
        }
        p.setColor(0xFF221B40);
        for (int x = 0; x < 256; x++) {
            c.drawRect(x, roof[x] - 2, x + 1, roof[x], p);
            c.drawRect(x, floor[x], x + 1, floor[x] + 2, p);
        }
        // Cristais.
        for (int i = 0; i < 16; i++) {
            boolean cyan = r.nextBoolean(), up = i % 3 != 0;
            int base = cyan ? 0xFF6FD6FF : 0xFFB98CFF, dark = cyan ? 0xFF2E7FA8 : 0xFF6A47B8;
            int x = 6 + r.nextInt(244), h = 8 + r.nextInt(16), w = 3 + r.nextInt(3);
            int y0 = up ? floor[Math.min(255, x)] : roof[Math.min(255, x)];
            halo(c, p, (0x60 << 24) | (base & 0xFFFFFF), x, up ? y0 - h / 2 : y0 + h / 2, h);
            for (int k = 0; k < h; k++) {
                int ww = Math.max(1, w - k * w / h);
                int yy = up ? y0 - k - 1 : y0 + k;
                px(c, p, dark, x - ww, yy, ww, 1);
                px(c, p, base, x, yy, ww, 1);
            }
        }
        // Partículas.
        for (int i = 0; i < 40; i++) {
            px(c, p, r.nextBoolean() ? 0x996FD6FF : 0x99B98CFF, r.nextInt(256), 20 + r.nextInt(110), 1, 1);
        }
        return b;
    }

    /** Acampamento noturno (menu START). */
    private static Bitmap camp() {
        Bitmap b = Bitmap.createBitmap(256, 150, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        int[] sky = {0xFF0D1030, 0xFF121540, 0xFF171A4A, 0xFF1C1C52, 0xFF201E58, 0xFF231F5C};
        for (int i = 0; i < sky.length; i++) px(c, p, sky[i], 0, i * 18, 256, 18);
        px(c, p, 0xFF231F5C, 0, 108, 256, 42);
        Random r = new Random(3);
        for (int i = 0; i < 70; i++) {
            int sx = r.nextInt(256), sy = r.nextInt(90);
            px(c, p, r.nextInt(5) == 0 ? 0xFFFFFFFF : 0x99D8DCFF, sx, sy, 1, 1);
        }
        fillRidge(c, p, ridge(r, 92, 2, 6), 0xFF2A2F6A, 150);
        fillRidge(c, p, ridge(r, 106, 2, 5), 0xFF1C1F4A, 150);
        px(c, p, 0xFF11122E, 0, 126, 256, 24);
        for (int i = 0; i < 12; i++) {
            int x = i < 6 ? 4 + i * 11 + r.nextInt(4) : 190 + (i - 6) * 11 + r.nextInt(4);
            pine(c, p, 0xFF0B0C22, x, 128 + r.nextInt(3), 22 + r.nextInt(14));
        }
        // Fogueira com halo grande.
        halo(c, p, 0xB0FF8A3D, 128, 128, 46);
        px(c, p, 0xFF4A2A1A, 118, 134, 20, 2);
        px(c, p, 0xFF3A2014, 121, 132, 14, 2);
        int[][] fire = {{0, 0xFFE8572E, 9, 6}, {1, 0xFFFF8A3D, 7, 9}, {2, 0xFFFFC14D, 4, 11}, {3, 0xFFFFF1A8, 2, 7}};
        for (int[] f : fire) {
            for (int k = 0; k < f[3]; k++) {
                int w = Math.max(1, f[2] - k * f[2] / f[3]);
                px(c, p, f[1], 128 - w / 2, 131 - k, w, 1);
            }
        }
        for (int i = 0; i < 6; i++) px(c, p, 0xCCFFC14D, 124 + r.nextInt(9), 110 + r.nextInt(14), 1, 1);
        return b;
    }

    /** Degradê do ORBE na cor média da capa. */
    static Shader orbeGlow(int color) {
        int rgb = color & 0xFFFFFF;
        return new RadialGradient(0f, 0f, 820f, new int[]{0xB0000000 | rgb, 0x40000000 | rgb, rgb},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    static Shader neonStroke(float l, float r) {
        return new LinearGradient(l, 0, r, 0, 0xFFFF2E88, 0xFF19F0FF, Shader.TileMode.CLAMP);
    }
}
