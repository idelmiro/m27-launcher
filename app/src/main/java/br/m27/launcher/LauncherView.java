package br.m27.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.KeyEvent;
import android.view.View;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Toda a interface desenhada num Canvas virtual de 1024x600, escalado para a tela, no mesmo
 * layout do launcher do RetroPC: abas Início | Sistemas | Favoritos | Coleções | Salvos (L1/R1),
 * rodapé com "START Menu" e dicas, menu do START sobre qualquer tela.
 */
final class LauncherView extends View {

    interface Host {
        /** modo: PLAY (A), RESUME (X, estado automático) ou SLOT_BASE + N (espaço N). */
        void launch(Library.Game game, int mode);
        List<Library.SystemEntry> systems();
        Collection filter();
        boolean hasCollection();
        void toggleCollection();
        List<Collection> collections();
        List<Library.Game> gamesOf(Collection c);
        /** null se o nome for inválido ou já existir. */
        Collection createCollection(String name);
        Collection renameCollection(Collection c, String name);
        boolean deleteCollection(Collection c);
        boolean isPinned(Collection c);
        boolean togglePin(Collection c);
        boolean addToCollection(Collection c, Library.Game g);
        boolean removeFromCollection(Collection c, Library.Game g);
        Store store();
        /** O jogo abre no RetroArch (tem estados salvos)? */
        boolean isRetro(Library.Game g);

        boolean claro();
        int tema();
        void setTema(int t);
        boolean continuar();
        void setContinuar(boolean on);
        /** Atalhos de estado no jogo (SELECT + R2 salvar, SELECT + L2 carregar). */
        boolean atalhos();
        boolean hasLeds();
        boolean leds();
        void setLeds(boolean on);
        void setAtalhos(boolean on);
        /** 0 = capa (nome e "Carregando…"), 1 = tela escura. */
        int transicao();
        void setTransicao(int t);
        int apagarMin();
        void setApagarMin(int min);
        int ordem();
        void setOrdem(int ordem);
        void movePin(Collection c, int d);
        /** Acerta o relógio (horário local no fuso dado) e o fuso; devolve se deu certo. */
        boolean setClock(int year, int month, int day, int hour, int minute, String tz);
        String timeZoneId();
        /** Nível de brilho, 1 a 10. */
        int brightness();
        void setBrightness(int pct);
        int volume();
        int volumeMax();
        void setVolume(int v);
        void rescan();
        List<String[]> sysInfo();
        void reboot();
        void shutdown();
    }

    static final int PLAY = 0, RESUME = 1, FRESH = 2, SLOT_BASE = 10;

    // Paleta do RetroPC (escuro / claro).
    private int bg, surface, text, text2, accent, rowText, onAccent, panel, selFill, infoColor;
    private Theme th;
    private final RectF tmpRect = new RectF();
    private final Path shapePath = new Path();
    private final Paint pixelPaint = new Paint();
    private final java.util.Map<String, Integer> avgColors = new java.util.HashMap<String, Integer>();
    private int orbeColor = 0xFF2D3B5A;
    private android.graphics.Shader orbeShader;

    private static final float W = 1024f, H = 600f;
    private static final float LIST_TOP = 132f, ROW_H = 50f, LIST_BOTTOM = 548f;
    private static final int VISIBLE = (int) ((LIST_BOTTOM - LIST_TOP) / ROW_H);

    static final String[] TABS = {"Início", "Sistemas", "Favoritos", "Coleções", "Salvos"};
    private static final int TAB_HOME = 0, TAB_SYSTEMS = 1, TAB_FAVS = 2, TAB_COLL = 3, TAB_SAVES = 4;
    private static final int SLOTS = 8;

    // Itens do menu do START.
    private static final int M_INFO = 0, M_CONTROLS = 1, M_HOMESTYLE = 2, M_THEME = 3, M_FILTER = 4, M_BRIGHT = 5, M_VOLUME = 6,
            M_SCREEN = 7, M_CONTINUE = 8, M_HOTKEYS = 9, M_TRANSITION = 10, M_CLOCK = 11, M_RESCAN = 12, M_REBOOT = 13,
            M_OFF = 14, M_LEDS = 15;
    private static final int MENU_N = 16;
    /** Submenus do START (ids acima dos itens). */
    private static final int G_LOOK = 100, G_GAMES = 101, G_SYS = 102, G_POWER = 103;
    private static final int[] MENU_MAIN = {M_VOLUME, M_BRIGHT, G_LOOK, G_GAMES, G_SYS, M_CONTROLS, G_POWER};
    private static final int[][] MENU_GROUPS = {
            {M_THEME, M_HOMESTYLE, M_TRANSITION},
            {M_CONTINUE, M_HOTKEYS, M_FILTER, M_RESCAN},
            {M_LEDS, M_SCREEN, M_INFO},
            {M_REBOOT, M_OFF},
    };
    private static final String[] GROUP_NAMES = {"Aparência", "Jogos", "Sistema", "Energia"};
    /** Submenu aberto (-1 = menu principal). */
    private int menuGroup = -1;
    /** Estilo do Início: false = fileira de capas, true = destaque (jogo em tela cheia + faixa). */
    private boolean destaque;
    private static final int STRIP_VISIBLE = 6;
    /** Minutos parado no launcher até apagar a tela (0 = nunca). */
    static final int[] APAGAR = {0, 2, 5, 10};
    static final String[] ORDENS = {"Nome", "Mais jogados", "Recentes"};

    // Fusos do Brasil sem horário de verão (o tzdata do Android 4.4 ainda tem o horário de verão
    // de São Paulo, abolido em 2019; estas cidades seguem o mesmo horário sem ele).
    static final String[][] FUSOS = {
            {"America/Fortaleza", "Brasília (UTC−3)"},
            {"America/Manaus", "Amazonas (UTC−4)"},
            {"America/Rio_Branco", "Acre (UTC−5)"},
            {"America/Noronha", "Noronha (UTC−2)"},
    };

    private final Host host;
    /** Paint que troca para a fonte negrito do tema quando pedem negrito. */
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG) {
        @Override
        public void setFakeBoldText(boolean b) {
            if (th != null && th.bold != null) {
                setTypeface(b ? th.bold : th.body);
                super.setFakeBoldText(false);
            } else {
                super.setFakeBoldText(b);
            }
        }
    };
    private final RectF rect = new RectF();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private int tab = TAB_HOME;
    private final int[] sel = new int[TABS.length];
    private final int[] top = new int[TABS.length];

    /** Sistema aberto na aba Sistemas (null = lista de sistemas). */
    private Library.SystemEntry openSystem;
    private List<Library.Game> systemGames = new ArrayList<Library.Game>();
    private int savedSystemSel, savedSystemTop;

    /** Aba Coleções: lista das coleções e a coleção aberta (null = lista). */
    private List<Collection> collList = new ArrayList<Collection>();
    private Collection openColl;
    private List<Library.Game> collGames = new ArrayList<Library.Game>();
    private int savedCollSel;

    // Janela de opções (SELECT): sobre um jogo, "adicionar à coleção…" ou sobre uma coleção.
    private static final int P_NONE = 0, P_GAME = 1, P_ADD = 2, P_COLL = 3;
    private static final int A_ADD_MENU = 1, A_REMOVE = 2, A_FAV = 3, A_OPEN = 4, A_RENAME = 5,
            A_DELETE = 6, A_NEW = 7, A_PIN = 8, A_SORT = 9, A_PIN_UP = 10, A_PIN_DOWN = 11, A_TOGGLE = 100;
    private int popup = P_NONE;
    private String popTitle;
    private final List<String> popItems = new ArrayList<String>();
    private final List<Integer> popActs = new ArrayList<Integer>();
    private int popSel;
    private Library.Game popGame;
    private Collection popColl;
    private List<Collection> popColls = new ArrayList<Collection>();
    private long popConfirmUntil;

    // Teclado na tela para dar nome a uma coleção.
    private static final int K_CREATE = 1, K_CREATE_ADD = 2, K_RENAME = 3;
    private static final String[] KB_ROWS = {"1234567890", "qwertyuiop", "asdfghjklç", "zxcvbnm-.'", "áéíóúâêôãõ"};
    private static final String[] KB_ACTIONS = {"Maiúsculas", "Espaço", "Apagar", "OK"};
    private boolean kbOpen;
    private final StringBuilder kbText = new StringBuilder();
    private int kbRow = 1, kbCol, kbPurpose;
    private boolean kbUpper;
    private String kbTitle;
    private Library.Game kbGame;
    private Collection kbColl;

    private final Covers covers;
    private final Path clip = new Path();

    // Grade de capas (Sistemas, Favoritos, Coleção): 5 colunas, 2 linhas visíveis.
    private static final int GRID_COLS = 5, GRID_ROWS = 2, HOME_VISIBLE = 4;
    // Sem legenda embaixo: as capas ocupam o espaço todo (o nome do selecionado fica no cabeçalho).
    private static final float TILE = 184f, GAP_X = 14f, GAP_Y = 20f, CAP_H = 0f, GRID_TOP = 134f;
    private static final float GRID_X0 = (1024f - (GRID_COLS * TILE + (GRID_COLS - 1) * GAP_X)) / 2f;
    /** Lista (false) ou Grade (true), por aba; lembrado em SharedPreferences "m27". */
    private final boolean[] grid = new boolean[TABS.length];

    /** Aba Salvos: jogos com algum estado e o foco nos espaços. */
    private List<Library.Game> savedGames = new ArrayList<Library.Game>();
    private boolean slotFocus;
    private int slotSel;
    private int deleteArmed = -1;
    private long deleteUntil;
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24);

    // Menu do START.
    private boolean menuOpen, infoOpen, clockOpen, controlsOpen;
    /** Tela apagada por inatividade (o launcher desenha preto; o ajudante desliga a luz). */
    private boolean blank;
    /** Lista/Grade na lista de sistemas (a aba Sistemas tem duas páginas). */
    private boolean gridSysRoot;
    /** Letra grande que aparece ao pular com L2. */
    private String bigLetter;
    private long bigUntil;
    private final java.util.Map<String, Bitmap> sysIcons = new java.util.HashMap<String, Bitmap>();
    /** Editor de data e hora: dia, mês, ano, hora, minuto, fuso. */
    private final int[] clockVal = new int[6];
    private int clockField;
    private int menuSel;
    private List<String[]> info = new ArrayList<String[]>();
    private int confirmItem = -1;
    private long confirmUntil;

    private int battery = -1;
    private boolean charging;
    private String toast;
    private long toastUntil;
    private boolean busy;
    /** Transição para o jogo: enquanto não for null, cobre a tela. */
    private Library.Game opening;

    LauncherView(Context ctx, Host host) {
        super(ctx);
        this.host = host;
        setFocusable(true);
        setFocusableInTouchMode(true);
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        covers = new Covers(this);
        android.content.SharedPreferences pr = ctx.getSharedPreferences("m27", Context.MODE_PRIVATE);
        for (int t = 0; t < TABS.length; t++) grid[t] = pr.getBoolean("grade_" + t, false);
        gridSysRoot = pr.getBoolean("grade_sistemas", true);
        destaque = pr.getBoolean("inicio_destaque", false);
        applyTheme();
    }

    void applyTheme() {
        th = Theme.load(host.tema(), getContext().getAssets());
        bg = th.bg; surface = th.surface; text = th.text; text2 = th.text2; accent = th.accent;
        rowText = th.rowText; onAccent = th.onAccent; panel = th.panel; selFill = th.selFill; infoColor = th.info;
        paint.setTypeface(th.body);
        orbeShader = null;
        setBackgroundColor(bg);
        invalidate();
    }

    /** Painel na forma do tema (arredondado, cortado em diagonal ou quase reto). */
    private void shape(Canvas c, RectF r, float rx, float ry, Paint p) {
        if (th.corners == Theme.ROUND && th.id != Theme.ORBE) {
            c.drawRoundRect(r, rx, ry, p);
            return;
        }
        th.shape(shapePath, r.left, r.top, r.right, r.bottom, rx);
        c.drawPath(shapePath, p);
        // LUME: painéis com borda branca fina (13%), para destacar do fundo pintado.
        if (th.id == Theme.LUME && p.getStyle() == Paint.Style.FILL && p.getShader() == null
                && (p.getColor() == panel || p.getColor() == surface)) {
            int keep = p.getColor();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0x21FFFFFF);
            c.drawPath(shapePath, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(keep);
        }
    }

    /** Fundo da linha selecionada (listas, menus): preenchimento e o toque do tema. */
    private void selRow(Canvas c, RectF r, float rad) {
        paint.setColor(selFill);
        shape(c, r, rad, rad, paint);
        if (th.id == Theme.NEON || th.id == Theme.LUME) {
            paint.setStyle(Paint.Style.STROKE);
            if (th.id == Theme.LUME) {
                paint.setStrokeWidth(6f);
                paint.setColor(0x33FFB347);
                shape(c, r, rad, rad, paint);
                paint.setColor(accent);
            } else {
                paint.setShader(Theme.neonStroke(r.left, r.right));
            }
            paint.setStrokeWidth(2f);
            shape(c, r, rad, rad, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** Fundo de cada tema, desenhado antes de tudo. */
    private void drawBackdrop(Canvas c) {
        if (th.id == Theme.NEON && th.neon != null) {
            c.drawBitmap(th.neon, 0f, 0f, null);
        } else if (th.id == Theme.LUME) {
            Bitmap b = menuOpen ? th.camp : tab == TAB_HOME ? th.lake : th.cave;
            tmpRect.set(0f, 0f, W, H);
            c.drawBitmap(b, null, tmpRect, pixelPaint);
        } else if (th.id == Theme.ORBE) {
            int col = orbeColorFor(tab == TAB_HOME || gameList() != null ? selected() : null);
            if (orbeShader == null || col != orbeColor) {
                orbeColor = col;
                orbeShader = Theme.orbeGlow(col);
            }
            paint.setShader(orbeShader);
            c.drawRect(0f, 0f, W, H, paint);
            paint.setShader(null);
        }
    }

    /** Cor média da capa (calculada uma vez por jogo). */
    private int orbeColorFor(Library.Game g) {
        if (g == null) return 0xFF2D3B5A;
        // A cor vem da arte de fundo, se o jogo tiver; senão, da capa.
        Bitmap b = covers.art(g, Covers.FUNDO);
        String key = (b != null ? "f:" : "") + g.path;
        Integer known = avgColors.get(key);
        if (known != null) return known;
        if (b == null && !covers.artMissing(g, Covers.FUNDO)) return orbeColor;
        if (b == null) b = covers.get(g);
        if (b == null) return orbeColor;
        Bitmap one = Bitmap.createScaledBitmap(b, 1, 1, true);
        int col = one.getPixel(0, 0) | 0xFF000000;
        one.recycle();
        avgColors.put(key, col);
        return col;
    }

    void setBattery(int pct, boolean charging) {
        this.battery = pct;
        this.charging = charging;
        invalidate();
    }

    int battery() {
        return battery;
    }

    boolean charging() {
        return charging;
    }

    void setBusy(boolean busy) {
        this.busy = busy;
        invalidate();
    }

    void showOpening(Library.Game g) {
        opening = g;
        invalidate();
    }

    void clearOpening() {
        opening = null;
        invalidate();
    }

    void toast(String msg) {
        toast = msg;
        toastUntil = SystemClock.uptimeMillis() + 3500;
        invalidate();
        postInvalidateDelayed(3600);
    }

    /** Chamado quando a biblioteca, o histórico ou os estados mudam. */
    void refresh() {
        if (openSystem != null) {
            Library.SystemEntry again = null;
            for (Library.SystemEntry e : host.systems()) {
                if (e.sys.folder.equals(openSystem.sys.folder)) again = e;
            }
            openSystem = again;
            systemGames = again == null ? new ArrayList<Library.Game>() : sortGames(Library.listGames(again, host.filter()));
        }
        collList = host.collections();
        if (openColl != null) {
            Collection again = null;
            for (Collection c : collList) if (c.name.equals(openColl.name)) again = c;
            openColl = again;
            collGames = again == null ? new ArrayList<Library.Game>() : host.gamesOf(again);
        }
        scanSaved();
        thumbs.evictAll();
        covers.clear();
        if (infoOpen) info = host.sysInfo();
        clampAll();
        invalidate();
    }

    private void scanSaved() {
        List<Library.Game> out = new ArrayList<Library.Game>();
        List<Library.Game> known = host.store().known();
        for (int i = known.size() - 1; i >= 0; i--) {   // mais recente primeiro
            Library.Game g = known.get(i);
            if (!host.isRetro(g) || !new File(g.path).isFile()) continue;
            // Só os espaços numerados (o estado automático é o "Retomar", não aparece aqui).
            if (!RetroConfig.slots(g.path).isEmpty()) out.add(g);
        }
        savedGames = out;
        if (savedGames.isEmpty()) slotFocus = false;
    }

    // ---------------------------------------------------------------- dados da aba atual

    private List<Library.Game> gameList() {
        switch (tab) {
            case TAB_HOME: return host.store().history();
            case TAB_FAVS: return host.store().favorites();
            case TAB_SYSTEMS: return openSystem != null ? systemGames : null;
            case TAB_COLL: return openColl != null ? collGames : null;
            case TAB_SAVES: return savedGames;
            default: return null;
        }
    }

    private int itemCount() {
        if (tab == TAB_SYSTEMS && openSystem == null) return host.systems().size();
        if (tab == TAB_COLL && openColl == null) return collList.size() + 1;   // + "Nova coleção"
        List<Library.Game> l = gameList();
        return l == null ? 0 : l.size();
    }

    private Library.Game gameAt(int i) {
        List<Library.Game> list = gameList();
        if (list == null) return null;
        return i >= 0 && i < list.size() ? list.get(i) : null;
    }

    private Library.Game selected() {
        return gameAt(sel[tab]);
    }

    /** Página que mostra jogos e pode alternar Lista/Grade. */
    private boolean gridPage() {
        return tab == TAB_SYSTEMS || tab == TAB_FAVS || (tab == TAB_COLL && openColl != null);
    }

    private boolean sysRoot() {
        return tab == TAB_SYSTEMS && openSystem == null;
    }

    private boolean gridOn() {
        if (sysRoot()) return gridSysRoot;
        return gridPage() && grid[tab];
    }

    private void toggleGrid() {
        android.content.SharedPreferences.Editor e = getContext().getSharedPreferences("m27", Context.MODE_PRIVATE).edit();
        if (sysRoot()) {
            gridSysRoot = !gridSysRoot;
            e.putBoolean("grade_sistemas", gridSysRoot);
        } else {
            grid[tab] = !grid[tab];
            e.putBoolean("grade_" + tab, grid[tab]);
        }
        e.apply();
        clamp();
        invalidate();
    }

    /** Jogos de um sistema na ordem escolhida (Nome / Mais jogados / Recentes). */
    private List<Library.Game> sortGames(List<Library.Game> list) {
        final int o = host.ordem();
        if (o == 0) return list;
        final Store st = host.store();
        java.util.Collections.sort(list, new java.util.Comparator<Library.Game>() {
            @Override
            public int compare(Library.Game a, Library.Game b) {
                long[] ta = st.playTime(a.path), tb = st.playTime(b.path);
                long va = ta == null ? 0 : ta[o == 1 ? 0 : 1], vb = tb == null ? 0 : tb[o == 1 ? 0 : 1];
                if (va != vb) return va > vb ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return list;
    }

    /** Nome da linha i da página atual (para pular por letra). */
    private String labelAt(int i) {
        if (sysRoot()) {
            List<Library.SystemEntry> s = host.systems();
            return i < s.size() ? s.get(i).sys.label : null;
        }
        if (tab == TAB_COLL && openColl == null) return i < collList.size() ? collList.get(i).name : null;
        Library.Game g = gameAt(i);
        return g == null ? null : g.name;
    }

    private static String letterOf(String name) {
        if (name == null) return "";
        String n = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD);
        for (int k = 0; k < n.length(); k++) {
            char ch = n.charAt(k);
            if (Character.isLetter(ch)) return String.valueOf(Character.toUpperCase(ch));
            if (Character.isDigit(ch)) return "#";
        }
        return "#";
    }

    /** L2: vai para o primeiro item da próxima letra (volta ao começo depois do Z). */
    private void jumpLetter() {
        int n = itemCount();
        if (n == 0 || tab == TAB_HOME) return;
        String cur = letterOf(labelAt(sel[tab]));
        int target = -1;
        for (int k = 1; k <= n; k++) {
            int i = (sel[tab] + k) % n;
            String l = labelAt(i);
            if (l == null) continue;
            if (!letterOf(l).equals(cur)) {
                target = i;
                break;
            }
        }
        if (target < 0) return;
        sel[tab] = target;
        clamp();
        bigLetter = letterOf(labelAt(target));
        bigUntil = SystemClock.uptimeMillis() + 700;
        postInvalidateDelayed(750);
        invalidate();
    }

    private void drawBigLetter(Canvas c) {
        if (bigLetter == null || SystemClock.uptimeMillis() > bigUntil) return;
        rect.set(W / 2f - 70f, H / 2f - 80f, W / 2f + 70f, H / 2f + 60f);
        paint.setColor(0xE0000000 | (surface & 0xFFFFFF));
        shape(c, rect, 22f, 22f, paint);
        paint.setTextSize(84f);
        paint.setFakeBoldText(true);
        paint.setColor(accent);
        c.drawText(bigLetter, W / 2f - paint.measureText(bigLetter) / 2f, H / 2f + 20f, paint);
        paint.setFakeBoldText(false);
    }

    void setBlank(boolean b) {
        if (blank == b) return;
        blank = b;
        invalidate();
    }

    boolean isBlank() {
        return blank;
    }

    private Bitmap sysIcon(String folder) {
        if (sysIcons.containsKey(folder)) return sysIcons.get(folder);
        Bitmap b = null;
        try {
            java.io.InputStream in = getContext().getAssets().open("sistemas/" + folder + ".png");
            b = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
        } catch (Exception ignored) {
        }
        sysIcons.put(folder, b);
        return b;
    }

    /** Sistemas em grade: ícone do console (libretro, CC BY 4.0), nome e número de jogos. */
    private void drawSystemGrid(Canvas c, int n) {
        List<Library.SystemEntry> systems = host.systems();
        android.graphics.ColorFilter tint = new android.graphics.PorterDuffColorFilter(text, android.graphics.PorterDuff.Mode.SRC_IN);
        android.graphics.ColorFilter tintOn = new android.graphics.PorterDuffColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN);
        for (int k = 0; k < GRID_COLS * GRID_ROWS; k++) {
            int i = top[tab] + k;
            if (i >= n) break;
            Library.SystemEntry e = systems.get(i);
            float x = GRID_X0 + (k % GRID_COLS) * (TILE + GAP_X);
            float y = GRID_TOP + (k / GRID_COLS) * (TILE + CAP_H + GAP_Y);
            boolean on = i == sel[tab];
            rect.set(x, y, x + TILE, y + TILE);
            paint.setColor(surface);
            shape(c, rect, 10f, 10f, paint);
            Bitmap ic = sysIcon(e.sys.folder);
            if (ic != null) {
                float is = 96f;
                RectF dst = new RectF(x + (TILE - is) / 2f, y + 22f, x + (TILE + is) / 2f, y + 22f + is);
                paint.setFilterBitmap(true);
                paint.setColorFilter(on ? tintOn : tint);
                c.drawBitmap(ic, null, dst, paint);
                paint.setColorFilter(null);
            }
            paint.setTextSize(17f);
            paint.setFakeBoldText(true);
            paint.setColor(on ? text : rowText);
            String name = ellipsize(e.sys.label, TILE - 16f);
            c.drawText(name, x + (TILE - paint.measureText(name)) / 2f, y + TILE - 36f, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(14f);
            paint.setColor(text2);
            String cnt = e.count + (e.count == 1 ? " jogo" : " jogos");
            c.drawText(cnt, x + (TILE - paint.measureText(cnt)) / 2f, y + TILE - 14f, paint);
            if (on) {
                rect.set(x + 1.5f, y + 1.5f, x + TILE - 1.5f, y + TILE - 1.5f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setColor(accent);
                shape(c, rect, 10f, 10f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        int rows = (n + GRID_COLS - 1) / GRID_COLS;
        if (rows > GRID_ROWS) {
            float h = LIST_BOTTOM - GRID_TOP;
            float th = Math.max(24f, h * GRID_ROWS / rows);
            float ty = GRID_TOP + (h - th) * (top[tab] / GRID_COLS) / (rows - GRID_ROWS);
            float sx = W - 14f;
            paint.setColor(surface);
            rect.set(sx, GRID_TOP, sx + 4f, LIST_BOTTOM);
            shape(c, rect, 2f, 2f, paint);
            paint.setColor(text2);
            rect.set(sx, ty, sx + 4f, ty + th);
            shape(c, rect, 2f, 2f, paint);
        }
    }

    private void clampAll() {
        int saveTab = tab;
        for (int t = 0; t < TABS.length; t++) {
            tab = t;
            clamp();
        }
        tab = saveTab;
    }

    private void clamp() {
        int n = itemCount();
        if (sel[tab] >= n) sel[tab] = Math.max(0, n - 1);
        if (sel[tab] < 0) sel[tab] = 0;
        if (tab == TAB_HOME) {
            // Janela de 4 capas: a seleção anda dentro dela; a fileira só rola na ponta.
            if (sel[tab] < top[tab]) top[tab] = sel[tab];
            int vis = destaque ? STRIP_VISIBLE : HOME_VISIBLE;
            if (sel[tab] >= top[tab] + vis) top[tab] = sel[tab] - vis + 1;
            top[tab] = Math.max(0, Math.min(top[tab], Math.max(0, n - vis)));
            return;
        }
        if (gridOn()) {
            int row = sel[tab] / GRID_COLS, topRow = top[tab] / GRID_COLS;
            if (row < topRow) topRow = row;
            if (row >= topRow + GRID_ROWS) topRow = row - GRID_ROWS + 1;
            top[tab] = Math.max(0, topRow) * GRID_COLS;
            return;
        }
        if (sel[tab] < top[tab]) top[tab] = sel[tab];
        if (sel[tab] >= top[tab] + VISIBLE) top[tab] = sel[tab] - VISIBLE + 1;
        if (top[tab] < 0) top[tab] = 0;
    }

    // ---------------------------------------------------------------- entrada

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (busy || opening != null) return true;
        if (kbOpen) return kbKey(keyCode);
        if (popup != P_NONE) return popKey(keyCode);
        if (menuOpen) return menuKey(keyCode);
        if (tab == TAB_SAVES && slotFocus) return slotKey(keyCode);
        if (gridOn() || (tab == TAB_HOME && itemCount() > 0)) {
            int step = tab == TAB_HOME ? 1 : GRID_COLS;
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_LEFT: move(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: move(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: move(-step); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: move(step); return true;
                default: break;
            }
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                move(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                move(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                move(-VISIBLE);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                move(VISIBLE);
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_PAGE_UP:
                switchTab(-1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_R1:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                switchTab(1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                pressA();
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                pressB();
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                pressX();
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                pressY();
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                openMenu();
                return true;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                pressSelect();
                return true;
            case KeyEvent.KEYCODE_BUTTON_R2:
                pressOptions();
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
                jumpLetter();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    private void move(int d) {
        int n = itemCount();
        if (n == 0) return;
        sel[tab] = Math.max(0, Math.min(n - 1, sel[tab] + d));
        clamp();
        invalidate();
    }

    private void switchTab(int d) {
        goTab((tab + d + TABS.length) % TABS.length);
    }

    private void goTab(int t) {
        tab = t;
        slotFocus = false;
        clamp();
        invalidate();
    }

    private void pressA() {
        if (tab == TAB_SYSTEMS && openSystem == null) {
            List<Library.SystemEntry> systems = host.systems();
            if (sel[tab] >= systems.size()) return;
            savedSystemSel = sel[tab];
            savedSystemTop = top[tab];
            openSystem = systems.get(sel[tab]);
            systemGames = sortGames(Library.listGames(openSystem, host.filter()));
            sel[tab] = 0;
            top[tab] = 0;
            invalidate();
            return;
        }
        if (tab == TAB_COLL && openColl == null) {
            if (sel[tab] >= collList.size()) {
                openKeyboard(K_CREATE, "Nome da nova coleção", "", null, null);
                return;
            }
            openCollection(collList.get(sel[tab]));
            return;
        }
        if (tab == TAB_SAVES) {
            if (selected() == null) return;
            slotFocus = true;
            slotSel = lastFilledSlot(selected());
            deleteArmed = -1;
            invalidate();
            return;
        }
        Library.Game g = selected();
        if (g == null) return;
        if (tab == TAB_HOME && destaque && host.isRetro(g) && RetroConfig.hasAuto(g.path)) host.launch(g, RESUME);
        else host.launch(g, PLAY);
    }

    private void pressB() {
        if (tab == TAB_SYSTEMS && openSystem != null) {
            openSystem = null;
            sel[tab] = savedSystemSel;
            top[tab] = savedSystemTop;
            clamp();
            invalidate();
        } else if (tab == TAB_COLL && openColl != null) {
            openColl = null;
            sel[tab] = savedCollSel;
            top[tab] = 0;
            clamp();
            invalidate();
        } else if (tab != TAB_HOME) {
            goTab(TAB_HOME);
        }
    }

    /** X: retoma o estado automático. */
    private void pressX() {
        Library.Game g = selected();
        if (g == null) return;
        if (tab == TAB_HOME && destaque) {
            host.launch(g, hasAnyState(g) ? FRESH : PLAY);
            return;
        }
        if (!host.isRetro(g)) {
            toast("Este emulador tem o próprio menu de estados.");
        } else if (!RetroConfig.hasAuto(g.path)) {
            toast("Nenhum estado para retomar ainda.");
        } else {
            host.launch(g, RESUME);
        }
    }

    /** Y: favorito. */
    private void pressY() {
        Library.Game g = selected();
        if (g == null) return;
        boolean fav = host.store().toggleFavorite(g);
        toast(fav ? "Adicionado aos favoritos" : "Removido dos favoritos");
        clamp();
        invalidate();
    }

    /**
     * SELECT, como no RetroPC: Início <-> Sistemas; numa lista de jogos alterna Lista/Grade;
     * na lista de coleções abre as opções da coleção.
     */
    private void pressSelect() {
        if (tab == TAB_HOME) {
            goTab(TAB_SYSTEMS);
        } else if (gridPage()) {
            toggleGrid();
        } else if (tab == TAB_COLL && openColl == null) {
            pressOptions();
        }
    }

    /** R2: opções do jogo selecionado (coleções, favorito) ou da coleção selecionada. */
    private void pressOptions() {
        if (tab == TAB_COLL && openColl == null) {
            if (sel[tab] < collList.size()) openCollMenu(collList.get(sel[tab]));
            return;
        }
        Library.Game g = selected();
        if (g != null) openGameMenu(g);
    }

    private void openCollection(Collection c) {
        savedCollSel = sel[TAB_COLL];
        openColl = c;
        collGames = host.gamesOf(c);
        sel[TAB_COLL] = 0;
        top[TAB_COLL] = 0;
        invalidate();
    }

    // ---- janela de opções

    private void popStart(int kind, String title) {
        popup = kind;
        popTitle = title;
        popItems.clear();
        popActs.clear();
        popSel = 0;
        popConfirmUntil = 0;
    }

    private void popAdd(String label, int act) {
        popItems.add(label);
        popActs.add(act);
    }

    private void openGameMenu(Library.Game g) {
        popStart(P_GAME, g.name);
        popGame = g;
        popAdd("Adicionar à coleção…", A_ADD_MENU);
        if (tab == TAB_COLL && openColl != null) popAdd("Remover de \u201c" + openColl.name + "\u201d", A_REMOVE);
        popAdd(host.store().isFavorite(g.path) ? "Tirar dos favoritos" : "Adicionar aos favoritos", A_FAV);
        if (tab == TAB_SYSTEMS && openSystem != null) {
            popAdd("Ordenar por: " + ORDENS[host.ordem()] + "  \u203a  " + ORDENS[(host.ordem() + 1) % ORDENS.length], A_SORT);
        }
        invalidate();
    }

    private void openAddMenu(Library.Game g) {
        popStart(P_ADD, "Adicionar a uma coleção");
        popGame = g;
        popColls = host.collections();
        for (int i = 0; i < popColls.size(); i++) {
            Collection c = popColls.get(i);
            popAdd((c.contains(g) ? "\u2713 " : "") + c.name, A_TOGGLE + i);
        }
        popAdd("+ Nova coleção…", A_NEW);
        invalidate();
    }

    private void openCollMenu(Collection c) {
        popStart(P_COLL, c.name);
        popColl = c;
        popAdd("Abrir", A_OPEN);
        popAdd(host.isPinned(c) ? "Desafixar do topo" : "Fixar no topo", A_PIN);
        if (host.isPinned(c)) {
            int at = collList.indexOf(c);
            boolean prevPinned = at > 0 && host.isPinned(collList.get(at - 1));
            boolean nextPinned = at >= 0 && at + 1 < collList.size() && host.isPinned(collList.get(at + 1));
            if (prevPinned) popAdd("Subir na ordem", A_PIN_UP);
            if (nextPinned) popAdd("Descer na ordem", A_PIN_DOWN);
        }
        popAdd("Renomear", A_RENAME);
        popAdd("Apagar coleção", A_DELETE);
        invalidate();
    }

    private boolean popKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                popSel = (popSel + popItems.size() - 1) % popItems.size();
                popConfirmUntil = 0;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                popSel = (popSel + 1) % popItems.size();
                popConfirmUntil = 0;
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                popAction(popActs.get(popSel));
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BUTTON_R2:
                if (popup == P_ADD) openGameMenu(popGame);
                else popup = P_NONE;
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                popup = P_NONE;
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private boolean popConfirming() {
        return popConfirmUntil > SystemClock.uptimeMillis();
    }

    private void popAction(int act) {
        Library.Game g = popGame;
        switch (act) {
            case A_ADD_MENU:
                openAddMenu(g);
                return;
            case A_REMOVE:
                popup = P_NONE;
                if (host.removeFromCollection(openColl, g)) {
                    toast("Removido de \u201c" + openColl.name + "\u201d");
                    collGames = host.gamesOf(openColl);
                    clamp();
                } else {
                    toast("Não consegui salvar a coleção.");
                }
                return;
            case A_FAV:
                popup = P_NONE;
                toast(host.store().toggleFavorite(g) ? "Adicionado aos favoritos" : "Removido dos favoritos");
                clamp();
                return;
            case A_NEW:
                popup = P_NONE;
                openKeyboard(K_CREATE_ADD, "Nome da nova coleção", "", g, null);
                return;
            case A_OPEN:
                popup = P_NONE;
                openCollection(popColl);
                return;
            case A_SORT: {
                popup = P_NONE;
                host.setOrdem((host.ordem() + 1) % ORDENS.length);
                systemGames = sortGames(Library.listGames(openSystem, host.filter()));
                sel[tab] = 0;
                top[tab] = 0;
                clamp();
                toast("Ordenado por " + ORDENS[host.ordem()].toLowerCase(Locale.getDefault()));
                return;
            }
            case A_PIN_UP:
            case A_PIN_DOWN: {
                popup = P_NONE;
                Collection pc = popColl;
                host.movePin(pc, act == A_PIN_UP ? -1 : 1);
                collList = host.collections();
                int at = collList.indexOf(pc);
                if (at >= 0) sel[TAB_COLL] = at;
                clamp();
                return;
            }
            case A_PIN: {
                popup = P_NONE;
                Collection pc = popColl;
                boolean on = host.togglePin(pc);
                collList = host.collections();
                int at = collList.indexOf(pc);
                if (at >= 0) sel[TAB_COLL] = at;
                clamp();
                toast(on ? "\u201c" + pc.name + "\u201d fixada no topo" : "\u201c" + pc.name + "\u201d desafixada");
                return;
            }
            case A_RENAME:
                popup = P_NONE;
                openKeyboard(K_RENAME, "Novo nome da coleção", popColl.name, null, popColl);
                return;
            case A_DELETE:
                if (!popConfirming()) {
                    popConfirmUntil = SystemClock.uptimeMillis() + 3000;
                    postInvalidateDelayed(3100);
                    return;
                }
                popup = P_NONE;
                if (host.deleteCollection(popColl)) {
                    toast("Coleção \u201c" + popColl.name + "\u201d apagada (cópia em colecoes/.apagadas)");
                    collList = host.collections();
                    clamp();
                } else {
                    toast("Não consegui apagar a coleção.");
                }
                return;
            default:
                if (act >= A_TOGGLE) {
                    Collection c = popColls.get(act - A_TOGGLE);
                    popup = P_NONE;
                    boolean had = c.contains(g);
                    boolean ok = had ? host.removeFromCollection(c, g) : host.addToCollection(c, g);
                    if (!ok) toast("Não consegui salvar a coleção.");
                    else toast((had ? "Removido de \u201c" : "Adicionado a \u201c") + c.name + "\u201d");
                    if (openColl != null) collGames = host.gamesOf(openColl);
                    collList = host.collections();
                    clamp();
                }
        }
    }

    // ---- teclado na tela

    private void openKeyboard(int purpose, String title, String initial, Library.Game g, Collection c) {
        kbOpen = true;
        kbPurpose = purpose;
        kbTitle = title;
        kbGame = g;
        kbColl = c;
        kbText.setLength(0);
        kbText.append(initial);
        kbRow = 1;
        kbCol = 0;
        kbUpper = initial.length() == 0;
        invalidate();
    }

    private int kbCols(int row) {
        return row < KB_ROWS.length ? KB_ROWS[row].length() : KB_ACTIONS.length;
    }

    private boolean kbKey(int keyCode) {
        int rows = KB_ROWS.length + 1;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                int old = kbRow;
                kbRow = (kbRow + (keyCode == KeyEvent.KEYCODE_DPAD_UP ? rows - 1 : 1)) % rows;
                // Mantém a coluna parecida ao passar entre as teclas e a linha de ações.
                if (old < KB_ROWS.length && kbRow == KB_ROWS.length) kbCol = Math.min(3, kbCol * 4 / 10);
                else if (old == KB_ROWS.length && kbRow < KB_ROWS.length) kbCol = Math.min(9, kbCol * 10 / 4 + 1);
                break;
            }
            case KeyEvent.KEYCODE_DPAD_LEFT:
                kbCol = (kbCol + kbCols(kbRow) - 1) % kbCols(kbRow);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                kbCol = (kbCol + 1) % kbCols(kbRow);
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (kbRow < KB_ROWS.length) kbType(KB_ROWS[kbRow].charAt(kbCol));
                else if (kbCol == 0) kbUpper = !kbUpper;
                else if (kbCol == 1) kbType(' ');
                else if (kbCol == 2) kbBackspace();
                else kbConfirm();
                break;
            case KeyEvent.KEYCODE_BUTTON_X:
                kbUpper = !kbUpper;
                break;
            case KeyEvent.KEYCODE_BUTTON_Y:
                kbType(' ');
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (kbText.length() == 0) kbOpen = false;
                else kbBackspace();
                break;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                kbOpen = false;
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                kbConfirm();
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private void kbType(char ch) {
        if (kbText.length() >= CollectionStore.MAX_NAME) return;
        if (ch == ' ' && (kbText.length() == 0 || kbText.charAt(kbText.length() - 1) == ' ')) return;
        String t = String.valueOf(ch);
        if (kbUpper) t = t.toUpperCase(new Locale("pt", "BR"));
        kbText.append(t);
        if (Character.isLetter(ch)) kbUpper = false;
    }

    private void kbBackspace() {
        if (kbText.length() > 0) kbText.setLength(kbText.length() - 1);
        if (kbText.length() == 0) kbUpper = true;
    }

    private void kbConfirm() {
        String name = CollectionStore.clean(kbText.toString());
        if (name.length() == 0) {
            toast("Digite um nome para a coleção.");
            return;
        }
        Collection result;
        if (kbPurpose == K_RENAME) {
            result = host.renameCollection(kbColl, name);
            if (result == null) {
                toast("Já existe uma coleção com esse nome.");
                return;
            }
            toast("Coleção renomeada para \u201c" + result.name + "\u201d");
        } else {
            result = host.createCollection(name);
            if (result == null) {
                toast("Já existe uma coleção com esse nome.");
                return;
            }
            if (kbPurpose == K_CREATE_ADD && kbGame != null) {
                host.addToCollection(result, kbGame);
                toast("Coleção \u201c" + result.name + "\u201d criada com " + kbGame.name);
            } else {
                toast("Coleção \u201c" + result.name + "\u201d criada. Use R2 sobre um jogo para adicionar.");
            }
        }
        kbOpen = false;
        collList = host.collections();
        if (tab == TAB_COLL && openColl == null) {
            for (int i = 0; i < collList.size(); i++) if (collList.get(i).name.equals(result.name)) sel[tab] = i;
        }
        if (openColl != null && kbColl == openColl) openColl = result;
        clamp();
    }

    // ---- espaços de salvamento (aba Salvos)

    /** Os espaços aparecem do mais novo para o mais antigo; o foco começa no mais novo. */
    private int lastFilledSlot(Library.Game g) {
        return 0;
    }

    /** Aviso de save por cima do jogo, nas cores do tema atual. */
    SaveWatcher.Style popupStyle() {
        SaveWatcher.Style st = new SaveWatcher.Style();
        st.panel = panel | 0xFF000000;
        st.text = text;
        st.text2 = text2;
        st.accent = accent;
        st.body = th.body;
        st.bold = th.bold;
        st.radius = th.corners == Theme.PIXEL ? 4f : th.corners == Theme.CUT ? 2f : 14f;
        return st;
    }

    private boolean slotKey(int keyCode) {
        Library.Game g = selected();
        if (g == null) {
            slotFocus = false;
            invalidate();
            return true;
        }
        List<Integer> ls = RetroConfig.slots(g.path);
        int n = ls.size();
        if (n == 0) {
            slotFocus = false;
            invalidate();
            return true;
        }
        if (slotSel >= n) slotSel = n - 1;
        int num = ls.get(slotSel);
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT: slotSel = (slotSel + n - 1) % n; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: slotSel = (slotSel + 1) % n; break;
            case KeyEvent.KEYCODE_DPAD_UP: if (slotSel >= 4) slotSel -= 4; break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (slotSel + 4 < n) slotSel += 4;
                else if (slotSel / 4 < (n - 1) / 4) slotSel = n - 1;
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                host.launch(g, SLOT_BASE + num);
                break;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (deleteArmed == slotSel && SystemClock.uptimeMillis() < deleteUntil) {
                    RetroConfig.deleteSlot(g.path, num);
                    deleteArmed = -1;
                    toast("Espaço " + num + " apagado");
                    thumbs.evictAll();
                    if (slotSel >= n - 1) slotSel = Math.max(0, n - 2);
                    scanSaved();
                    clamp();
                } else {
                    deleteArmed = slotSel;
                    deleteUntil = SystemClock.uptimeMillis() + 3000;
                    toast("Aperte X de novo para apagar o espaço " + num);
                }
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                slotFocus = false;
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                openMenu();
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    // ---- menu do START

    private void openMenu() {
        menuOpen = true;
        infoOpen = false;
        clockOpen = false;
        controlsOpen = false;
        menuGroup = -1;
        menuSel = MENU_MAIN[0];
        confirmItem = -1;
        invalidate();
    }

    private void openClock() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        clockVal[0] = cal.get(java.util.Calendar.DAY_OF_MONTH);
        clockVal[1] = cal.get(java.util.Calendar.MONTH) + 1;
        clockVal[2] = Math.max(2026, cal.get(java.util.Calendar.YEAR));
        clockVal[3] = cal.get(java.util.Calendar.HOUR_OF_DAY);
        clockVal[4] = cal.get(java.util.Calendar.MINUTE);
        clockVal[5] = 0;
        String tz = host.timeZoneId();
        for (int i = 0; i < FUSOS.length; i++) if (FUSOS[i][0].equals(tz)) clockVal[5] = i;
        clockField = 0;
        clockOpen = true;
    }

    private static int daysIn(int month, int year) {
        if (month == 2) return (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) ? 29 : 28;
        return (month == 4 || month == 6 || month == 9 || month == 11) ? 30 : 31;
    }

    private void clockStep(int d) {
        int[] min = {1, 1, 2020, 0, 0, 0};
        int[] max = {daysIn(clockVal[1], clockVal[2]), 12, 2099, 23, 59, FUSOS.length - 1};
        int f = clockField, span = max[f] - min[f] + 1;
        clockVal[f] = min[f] + ((clockVal[f] - min[f] + d) % span + span) % span;
        clockVal[0] = Math.min(clockVal[0], daysIn(clockVal[1], clockVal[2]));
    }

    private boolean clockKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                clockStep(1);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                clockStep(-1);
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                clockField = (clockField + 5) % 6;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                clockField = (clockField + 1) % 6;
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                clockOpen = false;
                boolean ok = host.setClock(clockVal[2], clockVal[1], clockVal[0], clockVal[3], clockVal[4],
                        FUSOS[clockVal[5]][0]);
                if (ok) {
                    clock.setTimeZone(java.util.TimeZone.getDefault());
                    toast("Relógio acertado: " + clock.format(new java.util.Date()));
                } else {
                    toast("Não consegui acertar o relógio.");
                }
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                clockOpen = false;
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                clockOpen = false;
                menuOpen = false;
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private void drawClock(Canvas c) {
        float cw = 640f, chh = 300f;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, 18f, 18f, paint);
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        c.drawText("Data e hora", x0 + 28f, y0 + 40f, paint);
        paint.setFakeBoldText(false);
        String[] labels = {"Dia", "Mês", "Ano", "Hora", "Min"};
        String[] vals = {two(clockVal[0]), two(clockVal[1]), String.valueOf(clockVal[2]), two(clockVal[3]), two(clockVal[4])};
        float[] widths = {78f, 78f, 116f, 78f, 78f};
        float total = 0f;
        for (float w : widths) total += w;
        total += 4 * 16f + 30f;
        float x = x0 + (cw - total) / 2f, y = y0 + 80f;
        for (int i = 0; i < 5; i++) {
            if (i == 3) x += 30f;   // separa a data da hora
            boolean on = clockField == i;
            rect.set(x, y + 22f, x + widths[i], y + 96f);
            paint.setColor(surface);
            shape(c, rect, 12f, 12f, paint);
            if (on) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setColor(accent);
                shape(c, rect, 12f, 12f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTextSize(15f);
            paint.setColor(text2);
            c.drawText(labels[i], x + (widths[i] - paint.measureText(labels[i])) / 2f, y + 12f, paint);
            paint.setTextSize(36f);
            paint.setFakeBoldText(true);
            paint.setColor(on ? accent : text);
            c.drawText(vals[i], x + (widths[i] - paint.measureText(vals[i])) / 2f, y + 72f, paint);
            paint.setFakeBoldText(false);
            x += widths[i] + 16f;
        }
        boolean tzOn = clockField == 5;
        rect.set(x0 + 28f, y0 + 196f, x0 + cw - 28f, y0 + 240f);
        paint.setColor(surface);
        shape(c, rect, 10f, 10f, paint);
        if (tzOn) {
            paint.setColor(accent);
            rect.set(x0 + 28f, y0 + 204f, x0 + 32f, y0 + 232f);
            shape(c, rect, 2f, 2f, paint);
        }
        paint.setTextSize(19f);
        paint.setColor(tzOn ? text : rowText);
        c.drawText("Fuso horário", x0 + 46f, y0 + 225f, paint);
        String tz = "‹  " + FUSOS[clockVal[5]][1] + "  ›";
        paint.setTextSize(17f);
        paint.setColor(tzOn ? accent : text2);
        c.drawText(tz, x0 + cw - 46f - paint.measureText(tz), y0 + 225f, paint);
        paint.setTextSize(15f);
        paint.setColor(text2);
        String hint = "Sem bateria de relógio: depois de desligado, a hora volta de onde parou.";
        c.drawText(hint, x0 + (cw - paint.measureText(hint)) / 2f, y0 + 276f, paint);
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    private boolean menuKey(int keyCode) {
        if (clockOpen) return clockKey(keyCode);
        if (controlsOpen) {
            if (keyCode == KeyEvent.KEYCODE_BUTTON_START) menuOpen = false;
            if (keyCode == KeyEvent.KEYCODE_BUTTON_A || keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_BACK
                    || keyCode == KeyEvent.KEYCODE_BUTTON_START || keyCode == KeyEvent.KEYCODE_ENTER) controlsOpen = false;
            invalidate();
            return true;
        }
        if (infoOpen) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_ESCAPE:
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_ENTER:
                    infoOpen = false;
                    break;
                case KeyEvent.KEYCODE_BUTTON_START:
                    infoOpen = false;
                    menuOpen = false;
                    break;
                default:
                    return true;
            }
            invalidate();
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                menuSel = nextItem(menuSel, -1);
                confirmItem = -1;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                menuSel = nextItem(menuSel, 1);
                confirmItem = -1;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (menuSel >= G_LOOK) break;
                adjust(menuSel, -1);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (menuSel >= G_LOOK) {
                    enterGroup(menuSel);
                    break;
                }
                adjust(menuSel, 1);
                break;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (menuSel >= G_LOOK) enterGroup(menuSel);
                else activate(menuSel);
                break;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (menuGroup >= 0) {
                    // B no submenu volta ao principal, com o grupo selecionado.
                    menuSel = G_LOOK + menuGroup;
                    menuGroup = -1;
                    confirmItem = -1;
                } else menuOpen = false;
                break;
            case KeyEvent.KEYCODE_BUTTON_START:
                menuOpen = false;
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private boolean itemShown(int i) {
        if (i == M_LEDS) return host.hasLeds();
        return i != M_FILTER || host.hasCollection();
    }

    private void enterGroup(int g) {
        menuGroup = g - G_LOOK;
        confirmItem = -1;
        List<Integer> l = menuList();
        menuSel = l.isEmpty() ? g : l.get(0);
    }

    /** Itens do menu aberto agora (principal ou submenu). */
    private List<Integer> menuList() {
        int[] src = menuGroup >= 0 ? MENU_GROUPS[menuGroup] : MENU_MAIN;
        List<Integer> l = new ArrayList<Integer>();
        for (int i : src) if (i >= G_LOOK || itemShown(i)) l.add(i);
        return l;
    }

    private int nextItem(int from, int d) {
        List<Integer> l = menuList();
        int at = l.indexOf(from);
        if (at < 0) return l.isEmpty() ? from : l.get(0);
        return l.get((at + d + l.size()) % l.size());
    }

    private void adjust(int item, int d) {
        switch (item) {
            case M_THEME:
                host.setTema((host.tema() + (d == 0 ? 1 : d) + Theme.N) % Theme.N);
                applyTheme();
                break;
            case M_FILTER:
                host.toggleCollection();
                break;
            case M_BRIGHT:
                host.setBrightness(Math.max(1, Math.min(10, host.brightness() + d)));
                break;
            case M_VOLUME:
                host.setVolume(Math.max(0, Math.min(host.volumeMax(), host.volume() + d)));
                break;
            case M_CONTINUE:
                host.setContinuar(!host.continuar());
                break;
            case M_HOTKEYS:
                host.setAtalhos(!host.atalhos());
                break;
            case M_LEDS:
                host.setLeds(!host.leds());
                break;
            case M_HOMESTYLE:
                destaque = !destaque;
                getContext().getSharedPreferences("m27", Context.MODE_PRIVATE).edit().putBoolean("inicio_destaque", destaque).apply();
                if (tab == TAB_HOME) clamp();
                break;
            case M_TRANSITION:
                host.setTransicao(1 - host.transicao());
                break;
            case M_SCREEN: {
                int k = 0;
                for (int i = 0; i < APAGAR.length; i++) if (APAGAR[i] == host.apagarMin()) k = i;
                host.setApagarMin(APAGAR[(k + d + APAGAR.length) % APAGAR.length]);
                break;
            }
            default:
                break;
        }
    }

    private void activate(int item) {
        switch (item) {
            case M_INFO:
                info = host.sysInfo();
                infoOpen = true;
                break;
            case M_CLOCK:
                openClock();
                break;
            case M_CONTROLS:
                controlsOpen = true;
                break;
            case M_RESCAN:
                menuOpen = false;
                host.rescan();
                toast("Procurando jogos…");
                break;
            case M_REBOOT:
            case M_OFF:
                if (confirmed(item)) {
                    menuOpen = false;
                    if (item == M_REBOOT) host.reboot();
                    else host.shutdown();
                } else {
                    confirmItem = item;
                    confirmUntil = SystemClock.uptimeMillis() + 3000;
                    postInvalidateDelayed(3100);
                }
                break;
            case M_BRIGHT:
            case M_VOLUME:
            case M_SCREEN:
            case M_HOMESTYLE:
                break;
            default:
                adjust(item, 1);
        }
    }

    private String[] menuItem(int i) {
        switch (i) {
            case M_INFO: return new String[]{"Informações do sistema", ""};
            case M_CONTROLS: return new String[]{"Controles", ""};
            case M_HOMESTYLE: return new String[]{"Estilo do Início", destaque ? "‹  Destaque  ›" : "‹  Fileira  ›"};
            case M_SCREEN: return new String[]{"Apagar a tela parado", host.apagarMin() == 0 ? "‹  Nunca  ›" : "‹  " + host.apagarMin() + " min  ›"};
            case M_THEME: return new String[]{"Tema", "‹  " + Theme.NOMES[host.tema()] + "  ›"};
            case M_FILTER: return new String[]{"Sistemas mostra", host.filter() != null ? "Só as coleções" : "Todos os jogos"};
            case M_BRIGHT: return new String[]{"Brilho", "‹  " + host.brightness() + " de 10  ›"};
            case M_VOLUME: return new String[]{"Volume", "‹  " + host.volume() + " de " + host.volumeMax() + "  ›"};
            case M_CONTINUE: return new String[]{"Continuar de onde parou", host.continuar() ? "Ligado" : "Desligado"};
            case M_HOTKEYS: return new String[]{"Atalhos de save no jogo", host.atalhos() ? "Ligado" : "Desligado"};
            case M_LEDS: return new String[]{"LEDs dos analógicos", host.leds() ? "Ligados" : "Desligados"};
            case M_TRANSITION: return new String[]{"Transição", host.transicao() == 0 ? "Capa" : "Tela escura"};
            case M_CLOCK: return new String[]{"Data e hora", new SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.getDefault()).format(new java.util.Date())};
            case M_RESCAN: return new String[]{"Atualizar jogos", ""};
            case M_REBOOT: return new String[]{confirmed(i) ? "Aperte A de novo para reiniciar" : "Reiniciar", ""};
            case M_OFF: return new String[]{confirmed(i) ? "Aperte A de novo para desligar" : "Desligar", ""};
            case G_LOOK: return new String[]{"Aparência", Theme.NOMES[host.tema()] + "  ›"};
            case G_GAMES: return new String[]{"Jogos", (host.continuar() ? "Continuar ligado" : "Continuar desligado") + "  ›"};
            case G_SYS: return new String[]{"Sistema", "›"};
            case G_POWER: return new String[]{"Energia", (battery >= 0 ? "Bateria " + battery + "%" : "") + "  ›"};
            default: return new String[]{"", ""};
        }
    }

    private boolean confirmed(int i) {
        return confirmItem == i && SystemClock.uptimeMillis() < confirmUntil;
    }

    // ---------------------------------------------------------------- desenho

    @Override
    protected void onDraw(Canvas c) {
        if (blank) {
            c.drawColor(0xFF000000);
            return;
        }
        c.drawColor(opening != null && host.transicao() == 1 ? 0xFF000000 : bg);
        float s = Math.min(getWidth() / W, getHeight() / H);
        c.save();
        c.translate((getWidth() - W * s) / 2f, (getHeight() - H * s) / 2f);
        c.scale(s, s);
        if (opening == null || host.transicao() == 0) drawBackdrop(c);
        if (opening != null) {
            if (host.transicao() == 0) drawOpening(c);
            c.restore();
            return;
        }
        drawTopBar(c);
        drawContent(c);
        drawFooter(c);
        if (menuOpen) drawMenu(c);
        if (popup != P_NONE) drawPopup(c);
        if (kbOpen) drawKeyboard(c);
        drawBigLetter(c);
        drawToast(c);
        c.restore();
        // Mantém o relógio atualizado.
        removeCallbacks(tick);
        postDelayed(tick, 20000);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            invalidate();
        }
    };

    private void drawOpening(Canvas c) {
        Library.Game g = opening;
        Systems.Sys sys = Systems.forFolder(g.system);
        paint.setFakeBoldText(true);
        paint.setTextSize(34f);
        paint.setColor(text);
        String name = ellipsize(g.name, W - 120f);
        c.drawText(name, (W - paint.measureText(name)) / 2f, 280f, paint);
        paint.setFakeBoldText(false);
        paint.setTextSize(19f);
        paint.setColor(text2);
        String sub = (sys != null ? sys.label + "  ·  " : "") + "Carregando…";
        c.drawText(sub, (W - paint.measureText(sub)) / 2f, 322f, paint);
    }

    private void drawTopBar(Canvas c) {
        paint.setTextSize(19f);
        float x = 24f;
        if (th.id == Theme.ORBE) {
            // Avatar redondo em degradê, como num console de fábrica.
            paint.setShader(new android.graphics.LinearGradient(24f, 16f, 62f, 54f, 0xFF6C8CFF, 0xFFE36CC4,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(43f, 35f, 19f, paint);
            paint.setShader(null);
            x = 74f;
        }
        for (int i = 0; i < TABS.length; i++) {
            String label = th.up(TABS[i]);
            float tw = paint.measureText(label);
            rect.set(x, 16f, x + tw + 32f, 54f);
            paint.setColor(i == tab ? accent : surface);
            shape(c, rect, 19f, 19f, paint);
            paint.setColor(i == tab ? onAccent : text2);
            paint.setFakeBoldText(i == tab);
            c.drawText(label, x + 16f, 42f, paint);
            paint.setFakeBoldText(false);
            x += tw + 32f + 10f;
        }

        // Hora e bateria no canto direito.
        paint.setTextSize(20f);
        paint.setColor(text);
        float right = W - 24f;
        if (battery >= 0) {
            String pct = battery + "%";
            float pw = paint.measureText(pct);
            c.drawText(pct, right - pw, 42f, paint);
            right -= pw + 8f;
            drawBattery(c, right - 30f, 26f, battery, charging);
            right -= 30f + 18f;
        }
        // Sem hora: o console não tem relógio com bateria (a hora se perde ao desligar).
    }

    private void drawBattery(Canvas c, float x, float y, int pct, boolean chg) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(text2);
        rect.set(x, y, x + 26f, y + 14f);
        shape(c, rect, 3f, 3f, paint);
        paint.setStyle(Paint.Style.FILL);
        rect.set(x + 26f, y + 4f, x + 29f, y + 10f);
        c.drawRect(rect, paint);
        paint.setColor(chg ? accent : (pct <= 15 ? 0xFFD9605B : text));
        rect.set(x + 3f, y + 3f, x + 3f + 20f * Math.max(0, Math.min(100, pct)) / 100f, y + 11f);
        c.drawRect(rect, paint);
    }

    private void drawContent(Canvas c) {
        String title;
        String empty;
        String modo = host.filter() != null ? "  ·  Só coleções" : "";
        switch (tab) {
            case TAB_HOME:
                title = "Jogados recentemente";
                empty = "Nenhum jogo jogado ainda. SELECT abre os Sistemas; R1 leva aos Favoritos e às Coleções.";
                title = "Últimos jogados";
                break;
            case TAB_SYSTEMS:
                if (openSystem == null) {
                    title = "Sistemas" + modo;
                    empty = host.filter() != null
                            ? "Nenhum jogo das coleções encontrado. START › Sistemas mostra › Todos os jogos."
                            : "Nenhum jogo encontrado. Procurando de novo…";
                } else {
                    title = openSystem.sys.label + "  ·  " + systemGames.size() + " jogos" + modo
                            + (host.ordem() != 0 ? "  ·  " + ORDENS[host.ordem()] : "");
                    empty = "Pasta vazia.";
                }
                break;
            case TAB_FAVS:
                title = "Favoritos";
                empty = "Nenhum favorito. Aperte Y sobre um jogo para marcar.";
                break;
            case TAB_COLL:
                title = openColl != null ? openColl.name + "  ·  " + collGames.size() + " jogos" : "Coleções";
                empty = openColl != null ? "Coleção vazia. Use R2 sobre um jogo para adicionar."
                        : "";
                break;
            default:
                title = "Salvos";
                empty = "Nenhum estado salvo ainda. No jogo, SELECT + START abre o menu para salvar.";
        }
        title = th.up(title);
        paint.setTextSize(17f);
        paint.setColor(th.id == Theme.NEON ? infoColor : text2);
        if (th.id != Theme.CLASSICO && th.id != Theme.CLARO) paint.setFakeBoldText(true);
        c.drawText(title, 32f, 104f, paint);
        paint.setFakeBoldText(false);

        // Detalhe do jogo selecionado, à direita do título.
        Library.Game g = selected();
        if (g != null && tab != TAB_SAVES && tab != TAB_HOME) {
            String d = gridOn() ? g.name : detail(g);
            paint.setTextSize(16f);
            d = ellipsize(d, W - 64f - paint.measureText(title) - 40f);
            paint.setTextSize(16f);
            paint.setColor(text2);
            c.drawText(d, W - 32f - paint.measureText(d), 104f, paint);
        }

        int n = itemCount();
        if (n == 0) {
            paint.setTextSize(20f);
            paint.setColor(text2);
            c.drawText(empty, 32f, LIST_TOP + 40f, paint);
            if (tab == TAB_SYSTEMS && openSystem == null) {
                paint.setTextSize(15f);
                float y = LIST_TOP + 80f;
                for (String line : Library.lastDiagnostics.split("   ")) {
                    c.drawText(line, 32f, y, paint);
                    y += 24f;
                }
            }
            return;
        }
        if (tab == TAB_HOME) {
            if (destaque) drawHomeHero(c);
            else drawHomeRow(c);
            return;
        }
        if (gridOn() && sysRoot()) {
            drawSystemGrid(c, n);
            return;
        }
        if (gridOn()) {
            drawGrid(c, n);
            return;
        }

        boolean coverPanel = gameList() != null && tab != TAB_SAVES;
        float listRight = tab == TAB_SAVES ? 440f : coverPanel ? 640f : W - 24f;
        for (int row = 0; row < VISIBLE; row++) {
            int i = top[tab] + row;
            if (i >= n) break;
            float y = LIST_TOP + row * ROW_H;
            boolean on = i == sel[tab];
            if (on) {
                rect.set(24f, y, listRight, y + ROW_H - 6f);
                selRow(c, rect, 12f);
                paint.setColor(tab == TAB_SAVES && slotFocus ? text2 : accent);
                rect.set(24f, y + 8f, 29f, y + ROW_H - 14f);
                shape(c, rect, 2.5f, 2.5f, paint);
            }
            String left, right;
            boolean fav = false;
            if (tab == TAB_SYSTEMS && openSystem == null) {
                Library.SystemEntry e = host.systems().get(i);
                left = e.sys.label;
                right = e.count + (e.count == 1 ? " jogo" : " jogos");
            } else if (tab == TAB_COLL && openColl == null) {
                if (i < collList.size()) {
                    Collection ci = collList.get(i);
                    left = ci.name;
                    fav = host.isPinned(ci);   // fixada: estrela dourada
                    right = ci.size() + (ci.size() == 1 ? " jogo" : " jogos");
                } else {
                    left = "+ Nova coleção";
                    right = "";
                }
            } else {
                Library.Game gi = gameAt(i);
                left = gi.name;
                Systems.Sys sys = Systems.forFolder(gi.system);
                right = (tab == TAB_SYSTEMS || tab == TAB_SAVES || sys == null) ? "" : sys.label;
                if (tab == TAB_SYSTEMS) {
                    long[] t = host.store().playTime(gi.path);
                    if (t != null && t[0] >= 60000) right = SysInfo.duration(t[0]);
                }
                fav = host.store().isFavorite(gi.path);
            }
            paint.setTextSize(21f);
            float leftX = 44f;
            if (fav) {
                paint.setColor(accent);
                c.drawText("★", leftX, y + 30f, paint);
                leftX += 26f;
            }
            paint.setTextSize(17f);
            float rw = paint.measureText(right);
            paint.setTextSize(21f);
            paint.setColor(on ? text : rowText);
            c.drawText(ellipsize(left, listRight - 24f - rw - leftX - 20f), leftX, y + 30f, paint);
            paint.setTextSize(17f);
            paint.setColor(text2);
            c.drawText(right, listRight - 20f - rw, y + 29f, paint);
        }

        if (n > VISIBLE) {
            float h = LIST_BOTTOM - LIST_TOP;
            float th = Math.max(24f, h * VISIBLE / n);
            float ty = LIST_TOP + (h - th) * top[tab] / (n - VISIBLE);
            float sx = tab == TAB_SAVES ? 448f : coverPanel ? 648f : W - 14f;
            paint.setColor(surface);
            rect.set(sx, LIST_TOP, sx + 4f, LIST_BOTTOM);
            shape(c, rect, 2f, 2f, paint);
            paint.setColor(text2);
            rect.set(sx, ty, sx + 4f, ty + th);
            shape(c, rect, 2f, 2f, paint);
        }

        if (tab == TAB_SAVES && g != null) drawSlots(c, g);
        if (coverPanel && g != null) drawCover(c, g);
    }

    /** Início: fileira de capas dos últimos jogados; o selecionado grande à esquerda. */
    private void drawHomeRow(Canvas c) {
        List<Library.Game> list = gameList();
        int first = top[tab];
        float x = 32f, bottom = 428f;
        for (int i = first; i < list.size() && i < first + HOME_VISIBLE; i++) {
            boolean on = i == sel[tab];
            float size = on ? 300f : 200f;
            drawTile(c, list.get(i), x, bottom - size, size, on, on ? 13f : 10f);
            x += size + 20f;
        }
        Library.Game g = list.get(sel[tab]);
        // Setas indicando que há mais jogos fora da tela.
        paint.setColor(text2);
        paint.setTextSize(26f);
        if (first > 0) c.drawText("‹", 10f, bottom - 90f, paint);
        if (first + HOME_VISIBLE < list.size()) c.drawText("›", W - 22f, bottom - 90f, paint);
        paint.setFakeBoldText(true);
        paint.setTextSize(30f);
        paint.setColor(text);
        c.drawText(ellipsize(g.name, W - 64f), 32f, 474f, paint);
        paint.setFakeBoldText(false);
        Systems.Sys sys = Systems.forFolder(g.system);
        long[] t = host.store().playTime(g.path);
        StringBuilder sb = new StringBuilder(sys != null ? sys.label : g.system);
        sb.append(" · ").append(played(t));
        paint.setTextSize(16f);
        paint.setColor(text2);
        c.drawText(ellipsize(sb.toString(), W - 64f), 32f, 502f, paint);
        if (host.isRetro(g) && RetroConfig.hasAuto(g.path)) {
            paint.setColor(accent);
            c.drawText("Estado salvo disponível", 32f, 528f, paint);
        }
    }

    private boolean hasAnyState(Library.Game g) {
        return host.isRetro(g) && Covers.stateShot(g.path) != null;
    }


    /** Fundo do destaque: a arte do jogo (LaunchBox); sem ela, o último estado salvo; sem ele, a capa bem borrada. */
    private Bitmap heroBackground(Library.Game g) {
        Bitmap fundo = covers.art(g, Covers.FUNDO);
        if (fundo != null) return fundo;
        // Enquanto a arte carrega (um instante), nada: evita piscar a foto do save antes dela.
        if (!covers.artMissing(g, Covers.FUNDO)) return null;
        File shot = host.isRetro(g) ? Covers.stateShot(g.path) : null;
        if (shot != null) {
            Bitmap b = thumb(shot);
            if (b != null) return b;
        }
        Bitmap cover = covers.get(g);
        if (cover == null) return null;
        String key = "borrada:" + g.path;
        Bitmap b = thumbs.get(key);
        if (b == null) {
            // Reduzir a 12 px e esticar com filtro dá um desfoque barato.
            Bitmap small = Bitmap.createScaledBitmap(cover, 12, Math.max(1, 12 * cover.getHeight() / cover.getWidth()), true);
            b = Bitmap.createScaledBitmap(small, 96, Math.max(1, 96 * cover.getHeight() / cover.getWidth()), true);
            thumbs.put(key, b);
        }
        return b;
    }

    /** Início, estilo Destaque: o jogo selecionado ocupa a tela; embaixo, a faixa com os outros recentes. */
    private void drawHomeHero(Canvas c) {
        List<Library.Game> list = gameList();
        Library.Game g = list.get(sel[tab]);
        float top0 = 64f, bottom = H - 44f;
        // Fundo cobrindo a área toda (corte central).
        Bitmap bgb = heroBackground(g);
        if (bgb != null) {
            float aw = W, ah = bottom - top0;
            float sc = Math.max(aw / bgb.getWidth(), ah / bgb.getHeight());
            float w = bgb.getWidth() * sc, h = bgb.getHeight() * sc;
            RectF dst = new RectF((aw - w) / 2f, top0 + (ah - h) / 2f, (aw + w) / 2f, top0 + (ah + h) / 2f);
            c.save();
            c.clipRect(0, top0, W, bottom);
            paint.setFilterBitmap(true);
            c.drawBitmap(bgb, null, dst, paint);
            c.restore();
        }
        // Escurece à esquerda (para ler o texto) e embaixo (para a faixa).
        int base = bg & 0xFFFFFF;
        paint.setShader(new android.graphics.LinearGradient(0, 0, W, 0,
                new int[]{0xF2000000 | base, 0xD8000000 | base, 0x70000000 | base}, new float[]{0f, 0.6f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, top0, W, bottom, paint);
        paint.setShader(new android.graphics.LinearGradient(0, 340f, 0, bottom,
                new int[]{0x00000000 | base, 0xF5000000 | base}, null, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 340f, W, bottom, paint);
        paint.setShader(null);

        // Capa grande com a borda dourada.
        float cs = 240f, cx = 40f, cy = 96f;
        drawTile(c, g, cx, cy, cs, true, 14f);

        // Texto ao lado.
        float tx = cx + cs + 36f, maxW = W - tx - 40f;
        Systems.Sys sys = Systems.forFolder(g.system);
        long[] t = host.store().playTime(g.path);
        StringBuilder sb = new StringBuilder(sys != null ? sys.label : g.system);
        sb.append("  ·  ").append(played(t));
        paint.setTextSize(17f);
        paint.setColor(accent);
        c.drawText(ellipsize(sb.toString(), maxW), tx, cy + 24f, paint);
        // Nome do jogo em texto (o logo do LaunchBox não é usado aqui, a pedido).
        float ny = cy + 74f;
        paint.setTextSize(36f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        for (String l : wrap(g.name, maxW, 2)) {
            c.drawText(l, tx, ny, paint);
            ny += 44f;
        }
        paint.setFakeBoldText(false);
        File shot = host.isRetro(g) ? Covers.stateShot(g.path) : null;
        if (shot != null) {
            paint.setTextSize(17f);
            paint.setColor(text2);
            List<Integer> sl = RetroConfig.slots(g.path);
            c.drawText(sl.isEmpty() ? "Save automático de onde parou" : "Último save: Espaço " + sl.get(0), tx, ny + 4f, paint);
            ny += 30f;
        }
        // Botões.
        boolean auto = host.isRetro(g) && RetroConfig.hasAuto(g.path);
        float by = Math.min(Math.max(ny + 16f, cy + 170f), bottom - 144f - 18f - 58f);
        float bx = heroButton(c, tx, by, "A", auto ? "Continuar" : "Jogar", true);
        if (shot != null) heroButton(c, bx + 14f, by, "X", "Jogar do início", false);

        // Faixa com os recentes.
        float ss = 144f, gap = 16f, sy = bottom - ss - 18f;
        int first = top[tab];
        float x = 40f;
        for (int i = first; i < list.size() && i < first + STRIP_VISIBLE; i++) {
            boolean on = i == sel[tab];
            drawTile(c, list.get(i), x, sy, ss, on, 10f);
            x += ss + gap;
        }
        paint.setColor(text2);
        paint.setTextSize(26f);
        if (first > 0) c.drawText("‹", 14f, sy + ss / 2f + 9f, paint);
        if (first + STRIP_VISIBLE < list.size()) c.drawText("›", W - 26f, sy + ss / 2f + 9f, paint);
    }

    /** Botão do destaque: "[A] Continuar". Devolve onde terminou. */
    private float heroButton(Canvas c, float x, float y, String key, String label, boolean primary) {
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        float lw = paint.measureText(label), kw = 30f, w = 18f + kw + 10f + lw + 22f, h = 48f;
        rect.set(x, y, x + w, y + h);
        paint.setColor(primary ? accent : (0xE0000000 | (surface & 0xFFFFFF)));
        shape(c, rect, h / 2f, h / 2f, paint);
        rect.set(x + 14f, y + 9f, x + 14f + kw, y + 39f);
        paint.setColor(primary ? (0x33000000) : (0xFF000000 | (bg & 0xFFFFFF)));
        shape(c, rect, 15f, 15f, paint);
        paint.setTextSize(16f);
        paint.setColor(primary ? 0xFF1D1F21 : accent);
        c.drawText(key, x + 14f + (kw - paint.measureText(key)) / 2f, y + 30f, paint);
        paint.setTextSize(19f);
        paint.setColor(primary ? 0xFF1D1F21 : text);
        c.drawText(label, x + 14f + kw + 12f, y + 31f, paint);
        paint.setFakeBoldText(false);
        return x + w;
    }

    /** Grade de capas 164x164, 5 colunas, legenda embaixo. */
    private void drawGrid(Canvas c, int n) {
        for (int k = 0; k < GRID_COLS * GRID_ROWS; k++) {
            int i = top[tab] + k;
            if (i >= n) break;
            Library.Game gi = gameAt(i);
            float x = GRID_X0 + (k % GRID_COLS) * (TILE + GAP_X);
            float y = GRID_TOP + (k / GRID_COLS) * (TILE + CAP_H + GAP_Y);
            boolean on = i == sel[tab];
            drawTile(c, gi, x, y, TILE, on, 10f);
        }
        int rows = (n + GRID_COLS - 1) / GRID_COLS;
        if (rows > GRID_ROWS) {
            float h = LIST_BOTTOM - GRID_TOP;
            float th = Math.max(24f, h * GRID_ROWS / rows);
            float ty = GRID_TOP + (h - th) * (top[tab] / GRID_COLS) / (rows - GRID_ROWS);
            float sx = W - 14f;
            paint.setColor(surface);
            rect.set(sx, GRID_TOP, sx + 4f, LIST_BOTTOM);
            shape(c, rect, 2f, 2f, paint);
            paint.setColor(text2);
            rect.set(sx, ty, sx + 4f, ty + th);
            shape(c, rect, 2f, 2f, paint);
        }
    }

    private static final int[] PLACE = {0xFF3B4A6B, 0xFF5B3B5E, 0xFF3D5E4A, 0xFF6B4A33, 0xFF33596B, 0xFF6B3B3B, 0xFF4A4A6B, 0xFF52603A};

    /** Uma capa num quadrado arredondado; sem capa, um quadro colorido com o nome. */
    private void drawTile(Canvas c, Library.Game g, float x, float y, float size, boolean on, float radius) {
        Bitmap b = covers.get(g);
        rect.set(x, y, x + size, y + size);
        c.save();
        if (on && th.id == Theme.ORBE) {
            paint.setColor(0x80000000);
            tmpRect.set(x + 2f, y + 8f, x + size + 2f, y + size + 10f);
            shape(c, tmpRect, radius, radius, paint);
        }
        th.shape(clip, x, y, x + size, y + size, radius);
        c.clipPath(clip);
        if (b != null) {
            paint.setColor(surface);
            c.drawRect(rect, paint);
            float sc = Math.min(size / b.getWidth(), size / b.getHeight());
            float w = b.getWidth() * sc, h = b.getHeight() * sc;
            RectF dst = new RectF(x + (size - w) / 2f, y + (size - h) / 2f, x + (size + w) / 2f, y + (size + h) / 2f);
            paint.setFilterBitmap(true);
            c.drawBitmap(b, null, dst, paint);
        } else {
            paint.setColor(PLACE[(g.system.hashCode() & 0x7fffffff) % PLACE.length]);
            c.drawRect(rect, paint);
            // Nome em até 4 linhas, centralizado.
            float ts = size >= 250f ? 26f : size >= 180f ? 20f : 16f;
            paint.setTextSize(ts);
            paint.setFakeBoldText(true);
            paint.setColor(0xFFF2F0EA);
            List<String> lines = wrap(g.name, size - 24f, 4);
            float lh = ts * 1.25f, ty = y + (size - lines.size() * lh) / 2f + ts;
            for (String l : lines) {
                c.drawText(l, x + (size - paint.measureText(l)) / 2f, ty, paint);
                ty += lh;
            }
            paint.setFakeBoldText(false);
            Systems.Sys sys = Systems.forFolder(g.system);
            paint.setTextSize(Math.max(12f, ts * 0.6f));
            paint.setColor(0xB0F2F0EA);
            String sl = ellipsize(sys != null ? sys.label : g.system, size - 20f);
            c.drawText(sl, x + (size - paint.measureText(sl)) / 2f, y + size - 12f, paint);
        }
        c.restore();
        if (on) {
            paint.setStyle(Paint.Style.STROKE);
            rect.set(x - 1.5f, y - 1.5f, x + size + 1.5f, y + size + 1.5f);
            if (th.id == Theme.LUME) {
                paint.setStrokeWidth(10f);
                paint.setColor(0x30FFB347);
                shape(c, rect, radius + 1f, radius + 1f, paint);
            }
            paint.setStrokeWidth(th.id == Theme.ORBE ? 4f : 3f);
            paint.setColor(accent);
            if (th.id == Theme.NEON) paint.setShader(Theme.neonStroke(x, x + size));
            shape(c, rect, radius + 1f, radius + 1f, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private List<String> wrap(String s, float max, int maxLines) {
        List<String> out = new ArrayList<String>();
        String[] words = s.split(" ");
        StringBuilder line = new StringBuilder();
        for (String w : words) {
            String tryL = line.length() == 0 ? w : line + " " + w;
            if (paint.measureText(tryL) <= max || line.length() == 0) {
                line.setLength(0);
                line.append(tryL);
            } else {
                out.add(line.toString());
                line.setLength(0);
                line.append(w);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        if (out.size() > maxLines) {
            List<String> cut = new ArrayList<String>(out.subList(0, maxLines));
            cut.set(maxLines - 1, ellipsize(cut.get(maxLines - 1) + "…", max));
            out = cut;
        }
        for (int i = 0; i < out.size(); i++) out.set(i, ellipsize(out.get(i), max));
        return out;
    }

    /** Quadro da capa à direita da lista. */
    private void drawCover(Canvas c, Library.Game g) {
        float x0 = 672f, y0 = LIST_TOP, bw = W - 24f - x0, bh = 330f;
        Bitmap b = covers.get(g);
        rect.set(x0, y0, x0 + bw, y0 + bh);
        paint.setColor(surface);
        shape(c, rect, 12f, 12f, paint);
        Systems.Sys sys = Systems.forFolder(g.system);
        if (b != null) {
            float sc = Math.min((bw - 16f) / b.getWidth(), (bh - 16f) / b.getHeight());
            float w = b.getWidth() * sc, h = b.getHeight() * sc;
            float x = x0 + (bw - w) / 2f, y = y0 + (bh - h) / 2f;
            rect.set(x, y, x + w, y + h);
            paint.setFilterBitmap(true);
            c.drawBitmap(b, null, rect, paint);
        } else {
            paint.setTextSize(24f);
            paint.setFakeBoldText(true);
            paint.setColor(text2);
            String label = sys != null ? sys.label : g.system;
            label = ellipsize(label, bw - 30f);
            c.drawText(label, x0 + (bw - paint.measureText(label)) / 2f, y0 + bh / 2f, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(14f);
            String hint = "Sem capa";
            c.drawText(hint, x0 + (bw - paint.measureText(hint)) / 2f, y0 + bh / 2f + 28f, paint);
        }
        // Nome completo embaixo, em até duas linhas.
        paint.setTextSize(17f);
        paint.setColor(text);
        float ty = y0 + bh + 30f;
        String name = g.name;
        int cut = name.length();
        while (cut > 1 && paint.measureText(name, 0, cut) > bw) cut--;
        if (cut < name.length()) {
            int sp = name.lastIndexOf(' ', cut);
            if (sp > cut / 2) cut = sp;
            c.drawText(name.substring(0, cut).trim(), x0, ty, paint);
            c.drawText(ellipsize(name.substring(cut).trim(), bw), x0, ty + 24f, paint);
            ty += 24f;
        } else {
            c.drawText(name, x0, ty, paint);
        }
        if (sys != null && tab != TAB_SYSTEMS) {
            paint.setTextSize(15f);
            paint.setColor(text2);
            c.drawText(sys.label, x0, ty + 24f, paint);
        }
    }

    /** "Jogado ontem · 1 h 05 min · Estado salvo disponível" */
    private String detail(Library.Game g) {
        long[] t = host.store().playTime(g.path);
        StringBuilder sb = new StringBuilder();
        sb.append(played(t));
        if (host.isRetro(g) && RetroConfig.hasAuto(g.path)) sb.append(" · Estado salvo disponível");
        return sb.toString();
    }

    /** "Nunca jogado", "Jogado por 1 h 05 min" ou "Já jogado" (sem datas: a hora não é confiável). */
    private static String played(long[] t) {
        if (t == null || (t[0] == 0 && t[1] == 0)) return "Nunca jogado";
        if (t[0] >= 60000) return "Jogado por " + SysInfo.duration(t[0]);
        return "Já jogado";
    }


    private void drawSlots(Canvas c, Library.Game g) {
        float x0 = 470f, y0 = LIST_TOP, cw = 122f, gap = 12f, th = cw * 3f / 4f, ch = th + 52f;
        // Todos os saves do jogo, do mais novo (o que o "Load State" do jogo carrega) ao mais antigo,
        // em duas fileiras de quatro que rolam com o cursor.
        List<Integer> ls = RetroConfig.slots(g.path);
        int n = ls.size(), rows = (n + 3) / 4;
        int first = Math.max(0, Math.min((slotFocus ? slotSel / 4 : 0) - 1, rows - 2));
        for (int i = first * 4; i < Math.min(n, first * 4 + SLOTS); i++) {
            int s = i;
            int k = i - first * 4, col = k % 4, row = k / 4;
            int num = ls.get(i);
            float x = x0 + col * (cw + gap), y = y0 + row * (ch + 18f);
            File st = RetroConfig.stateFile(g.path, num);
            boolean has = st.isFile();
            boolean on = slotFocus && s == slotSel;
            rect.set(x, y, x + cw, y + th);
            paint.setColor(surface);
            shape(c, rect, 8f, 8f, paint);
            Bitmap bmp = has ? thumb(RetroConfig.thumbFile(g.path, num)) : null;
            if (bmp != null) c.drawBitmap(bmp, null, rect, paint);
            if (has && s == 0) {
                paint.setTextSize(12f);
                paint.setFakeBoldText(true);
                String tag = this.th.up("Último");
                float tw = paint.measureText(tag) + 12f;
                rect.set(x + 4f, y + 4f, x + 4f + tw, y + 22f);
                paint.setColor(accent);
                shape(c, rect, 4f, 4f, paint);
                paint.setColor(onAccent);
                c.drawText(tag, x + 10f, y + 17f, paint);
                paint.setFakeBoldText(false);
                rect.set(x, y, x + cw, y + th);
            }
            if (on) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f);
                paint.setColor(deleteArmed == s && SystemClock.uptimeMillis() < deleteUntil ? 0xFFD9605B : accent);
                rect.set(x - 2f, y - 2f, x + cw + 2f, y + th + 2f);
                shape(c, rect, 9f, 9f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTextSize(15f);
            paint.setColor(on ? text : rowText);
            c.drawText("Espaço " + num, x + 2f, y + th + 20f, paint);
            paint.setTextSize(13f);
            paint.setColor(text2);

        }
        if (rows > 2) {
            paint.setTextSize(13f);
            paint.setColor(text2);
            String more = n + " saves" + (first + 2 < rows ? "  ·  ▼ mais antigos" : "") + (first > 0 ? "  ·  ▲ mais novos" : "");
            c.drawText(more, x0 + 2f, y0 + 2 * (ch + 18f) + 6f, paint);
        }
    }

    private Bitmap thumb(File f) {
        if (!f.isFile()) return null;
        String key = f.getPath() + "@" + f.lastModified();
        Bitmap b = thumbs.get(key);
        if (b != null) return b;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            b = BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Throwable t) {
            b = null;
        }
        if (b != null) thumbs.put(key, b);
        return b;
    }

    private String ellipsize(String s, float max) {
        if (paint.measureText(s) <= max) return s;
        int end = s.length();
        while (end > 1 && paint.measureText(s, 0, end) + paint.measureText("…") > max) end--;
        return s.substring(0, end) + "…";
    }

    private void drawFooter(Canvas c) {
        paint.setColor(surface);
        c.drawRect(0f, H - 44f, W, H, paint);
        float cy = H - 22f;
        float x = 24f;
        // No máximo 3 dicas, só as da tela atual; as outras ficam em START › Controles.
        List<String[]> hints = new ArrayList<String[]>();
        if (kbOpen) {
            hints.add(new String[]{"A", "Digitar"});
            hints.add(new String[]{"B", "Apagar"});
            hints.add(new String[]{"START", "OK"});
        } else if (popup != P_NONE) {
            hints.add(new String[]{"A", "Escolher"});
            hints.add(new String[]{"B", "Voltar"});
        } else if (menuOpen && clockOpen) {
            hints.add(new String[]{"✥", "Ajustar"});
            hints.add(new String[]{"A", "Salvar"});
            hints.add(new String[]{"B", "Cancelar"});
        } else if (menuOpen && (infoOpen || controlsOpen)) {
            hints.add(new String[]{"B", "Voltar"});
        } else if (menuOpen) {
            boolean grupo = menuSel >= G_LOOK;
            hints.add(new String[]{"A", grupo ? "Abrir" : "Escolher"});
            if (!grupo && menuFrac(menuSel) >= 0f || menuSel == M_THEME || menuSel == M_HOMESTYLE) hints.add(new String[]{"‹ ›", "Mudar"});
            hints.add(new String[]{"B", menuGroup >= 0 ? "Voltar" : "Fechar"});
        } else if (tab == TAB_SAVES && slotFocus) {
            hints.add(new String[]{"A", "Carregar"});
            hints.add(new String[]{"X", "Apagar"});
            hints.add(new String[]{"B", "Voltar"});
        } else {
            Library.Game g = selected();
            boolean auto = g != null && host.isRetro(g) && RetroConfig.hasAuto(g.path);
            boolean inside = (tab == TAB_SYSTEMS && openSystem != null) || (tab == TAB_COLL && openColl != null);
            if (tab == TAB_COLL && openColl == null) {
                if (sel[tab] >= collList.size()) hints.add(new String[]{"A", "Criar"});
                else {
                    hints.add(new String[]{"A", "Abrir"});
                    hints.add(new String[]{"R2", "Opções"});
                }
            } else if (tab == TAB_SYSTEMS && openSystem == null) {
                if (itemCount() > 0) hints.add(new String[]{"A", "Abrir"});
            } else if (tab == TAB_SAVES) {
                if (g != null) hints.add(new String[]{"A", "Ver saves"});
            } else if (g != null && tab == TAB_HOME && destaque) {
                hints.add(new String[]{"A", auto ? "Continuar" : "Jogar"});
                if (auto) hints.add(new String[]{"X", "Do início"});
            } else if (g != null) {
                hints.add(new String[]{"A", "Jogar"});
                if (auto && !inside) hints.add(new String[]{"X", "Retomar"});
            }
            if (inside) {
                if (g != null && hints.size() < 2) hints.add(new String[]{"R2", "Opções"});
                hints.add(new String[]{"B", "Voltar"});
            }
            else if (g != null && tab != TAB_SAVES && hints.size() < 2) hints.add(new String[]{"R2", "Opções"});
            if (hints.size() < 3) hints.add(new String[]{"START", "Menu"});
        }
        // Dicas alinhadas à direita.
        float total = 0;
        for (String[] h : hints) total += pillWidth(h) + 18f;
        float hx = Math.max(x, W - 24f - total + 18f);
        for (String[] h : hints) hx = pill(c, hx, cy, h[0], h[1]) + 18f;

        if (busy && opening == null) {
            paint.setTextSize(17f);
            paint.setColor(accent);
            c.drawText("Abrindo…", x + 24f, cy + 6f, paint);
        }
    }

    private float pillWidth(String[] h) {
        paint.setTextSize(15f);
        paint.setFakeBoldText(true);
        float bw = Math.max(26f, paint.measureText(h[0]) + 14f);
        paint.setFakeBoldText(false);
        paint.setTextSize(17f);
        return bw + 8f + paint.measureText(th.up(h[1]));
    }

    /** Desenha "[BOTÃO] texto" e devolve o x final. */
    private float pill(Canvas c, float x, float cy, String key, String label) {
        label = th.up(label);
        paint.setTextSize(15f);
        paint.setFakeBoldText(true);
        float bw = Math.max(26f, paint.measureText(key) + 14f);
        paint.setFakeBoldText(false);
        rect.set(x, cy - 13f, x + bw, cy + 13f);
        if (th.id == Theme.NEON) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setColor(infoColor);
            c.drawRect(rect, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(infoColor);
        } else if (th.id == Theme.ORBE) {
            paint.setColor(0xFF3A3E46);
            c.drawRoundRect(rect, 13f, 13f, paint);
            paint.setColor(text);
        } else {
            paint.setColor(th.id == Theme.LUME ? 0xFF2A1745 : bg);
            shape(c, rect, 13f, 13f, paint);
            paint.setColor(accent);
        }
        paint.setFakeBoldText(true);
        c.drawText(key, x + (bw - paint.measureText(key)) / 2f, cy + 5f, paint);
        paint.setFakeBoldText(false);
        x += bw + 8f;
        paint.setColor(text2);
        paint.setTextSize(17f);
        c.drawText(label, x, cy + 6f, paint);
        return x + paint.measureText(label);
    }

    private void drawMenu(Canvas c) {
        paint.setColor(th.scrim);
        c.drawRect(0f, 0f, W, H, paint);
        if (infoOpen) {
            drawInfo(c);
            return;
        }
        if (clockOpen) {
            drawClock(c);
            return;
        }
        if (controlsOpen) {
            drawControls(c);
            return;
        }
        List<Integer> items = menuList();
        boolean orbe = th.id == Theme.ORBE;
        float head = orbe ? 104f : 70f;
        float rowH = Math.min(42f, (H - 44f - (orbe ? 40f : 90f) - head + 70f) / items.size()), cw = orbe ? 470f : 560f;
        float chh = head + items.size() * rowH;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        if (orbe) {
            // "Central rápida": painel arredondado à direita, de cima a baixo.
            x0 = W - cw - 16f;
            y0 = 16f;
            chh = H - 44f - 32f;
            rowH = Math.min(52f, (chh - head - 12f) / items.size());
        }
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, orbe ? 26f : 18f, orbe ? 26f : 18f, paint);
        if (th.id == Theme.NEON) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            paint.setShader(Theme.neonStroke(x0, x0 + cw));
            shape(c, rect, 18f, 18f, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
        }
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(th.id == Theme.NEON ? accent : text);
        String mt = th.id == Theme.NEON ? "DIAGNÓSTICO" : orbe ? "Central rápida" : th.id == Theme.LUME ? "Acampamento" : "Menu";
        // No submenu, o título mostra o caminho: "Menu › Aparência".
        if (menuGroup >= 0) mt = th.up(mt + "  ›  " + GROUP_NAMES[menuGroup]);
        c.drawText(mt, x0 + 28f, y0 + 40f, paint);
        paint.setFakeBoldText(false);
        if (th.id == Theme.NEON && battery >= 0) {
            // Bateria como medidor em arco no canto do painel.
            gauge(c, x0 + cw - 44f, y0 + 34f, battery / 100f);
            paint.setTextSize(13f);
            paint.setColor(text2);
            String bt = "BAT " + battery + "%";
            c.drawText(bt, x0 + cw - 66f - paint.measureText(bt), y0 + 39f, paint);
        }
        if (orbe) {
            paint.setTextSize(44f);
            paint.setFakeBoldText(true);
            paint.setColor(text);
            String hora = battery >= 0 ? battery + "%" : "";
            c.drawText(hora, x0 + cw - 28f - paint.measureText(hora), y0 + 56f, paint);
            paint.setFakeBoldText(false);
            paint.setTextSize(15f);
            paint.setColor(text2);
            String bt = battery >= 0 ? (charging ? "Carregando" : "Bateria") : "";
            c.drawText(bt, x0 + cw - 28f - paint.measureText(bt), y0 + 82f, paint);
        }
        float y = y0 + head - 12f;
        for (int i : items) {
            boolean on = i == menuSel;
            if (on) {
                rect.set(x0 + 14f, y, x0 + cw - 14f, y + rowH - 4f);
                selRow(c, rect, 10f);
                paint.setColor(accent);
                rect.set(x0 + 14f, y + 8f, x0 + 18f, y + rowH - 12f);
                shape(c, rect, 2f, 2f, paint);
            }
            String[] it = menuItem(i);
            float ty = y + rowH / 2f + 6f;
            paint.setTextSize(19f);
            paint.setColor(confirmed(i) ? accent : (on ? text : rowText));
            c.drawText(th.up(it[0]), x0 + 32f, ty, paint);
            float frac = menuFrac(i);
            if (frac >= 0f && th.id != Theme.CLASSICO && th.id != Theme.CLARO) {
                float rx = x0 + cw - 32f;
                if (th.id == Theme.NEON) {
                    gauge(c, rx - 11f, y + rowH / 2f - 1f, frac);
                    rx -= 30f;
                } else if (th.id == Theme.LUME) {
                    for (int k = 9; k >= 0; k--) {
                        paint.setColor(k < Math.round(frac * 10f) ? 0xFFFFB36B : 0x40FFB36B);
                        c.drawRect(rx - 9f, y + rowH / 2f - 7f, rx, y + rowH / 2f + 5f, paint);
                        rx -= 11f;
                    }
                    rx -= 8f;
                } else {
                    tmpRect.set(rx - 110f, y + rowH / 2f - 5f, rx, y + rowH / 2f + 3f);
                    paint.setColor(0x33FFFFFF);
                    c.drawRoundRect(tmpRect, 4f, 4f, paint);
                    tmpRect.right = tmpRect.left + Math.max(8f, 110f * frac);
                    paint.setColor(text);
                    c.drawRoundRect(tmpRect, 4f, 4f, paint);
                    rx -= 122f;
                }
                String v = th.up(menuShort(i));
                paint.setTextSize(16f);
                paint.setColor(on ? accent : text2);
                c.drawText(v, rx - paint.measureText(v), ty, paint);
            } else if (it[1].length() > 0) {
                String v = th.up(it[1]);
                paint.setTextSize(17f);
                paint.setColor(on ? accent : text2);
                c.drawText(v, x0 + cw - 32f - paint.measureText(v), ty, paint);
            }
            y += rowH;
        }
    }

    /** Fração para os medidores do menu (brilho, volume, apagar tela); -1 para os outros itens. */
    private float menuFrac(int i) {
        switch (i) {
            case M_BRIGHT: return host.brightness() / 10f;
            case M_VOLUME: return host.volumeMax() > 0 ? host.volume() / (float) host.volumeMax() : 0f;
            case M_SCREEN: {
                int k = 0;
                for (int j = 0; j < APAGAR.length; j++) if (APAGAR[j] == host.apagarMin()) k = j;
                return k / (float) (APAGAR.length - 1);
            }
            default: return -1f;
        }
    }

    private String menuShort(int i) {
        switch (i) {
            case M_BRIGHT: return String.valueOf(host.brightness());
            case M_VOLUME: return String.valueOf(host.volume());
            default: return host.apagarMin() == 0 ? "Nunca" : host.apagarMin() + " min";
        }
    }

    /** Medidor em arco (NEON). */
    private void gauge(Canvas c, float cx, float cy, float frac) {
        tmpRect.set(cx - 11f, cy - 11f, cx + 11f, cy + 11f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(0x3319F0FF);
        c.drawArc(tmpRect, 135f, 270f, false, paint);
        paint.setColor(infoColor);
        c.drawArc(tmpRect, 135f, 270f * Math.max(0f, Math.min(1f, frac)), false, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPopup(Canvas c) {
        paint.setColor(th.scrim);
        c.drawRect(0f, 0f, W, H, paint);
        float rowH = 42f, cw = 600f;
        int shown = Math.min(popItems.size(), 9);
        int first = Math.max(0, Math.min(popSel - shown / 2, popItems.size() - shown));
        float chh = 74f + shown * rowH;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, 18f, 18f, paint);
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        c.drawText(ellipsize(th.up(popTitle), cw - 56f), x0 + 28f, y0 + 40f, paint);
        paint.setFakeBoldText(false);
        float y = y0 + 58f;
        for (int k = first; k < first + shown; k++) {
            boolean on = k == popSel;
            if (on) {
                rect.set(x0 + 14f, y, x0 + cw - 14f, y + rowH - 4f);
                selRow(c, rect, 10f);
                paint.setColor(accent);
                rect.set(x0 + 14f, y + 8f, x0 + 18f, y + rowH - 12f);
                shape(c, rect, 2f, 2f, paint);
            }
            String label = popItems.get(k);
            boolean warn = on && popActs.get(k) == A_DELETE && popConfirming();
            if (warn) label = "Aperte A de novo para apagar";
            paint.setTextSize(19f);
            paint.setColor(warn ? 0xFFD9605B : (on ? text : rowText));
            c.drawText(ellipsize(label, cw - 64f), x0 + 32f, y + 26f, paint);
            y += rowH;
        }
    }

    private void drawKeyboard(Canvas c) {
        paint.setColor(th.scrim);
        c.drawRect(0f, 0f, W, H, paint);
        float cw = 720f, chh = 470f;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, 18f, 18f, paint);
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        c.drawText(kbTitle, x0 + 28f, y0 + 40f, paint);
        paint.setFakeBoldText(false);
        // Campo de texto.
        rect.set(x0 + 24f, y0 + 56f, x0 + cw - 24f, y0 + 104f);
        paint.setColor(surface);
        shape(c, rect, 10f, 10f, paint);
        paint.setTextSize(24f);
        paint.setColor(text);
        String t = kbText.toString();
        float tx = x0 + 40f;
        c.drawText(t, tx, y0 + 89f, paint);
        paint.setColor(accent);
        float cx = tx + paint.measureText(t) + 2f;
        c.drawRect(cx, y0 + 66f, cx + 2f, y0 + 96f, paint);
        paint.setTextSize(13f);
        paint.setColor(text2);
        String cnt = t.length() + "/" + CollectionStore.MAX_NAME;
        c.drawText(cnt, x0 + cw - 36f - paint.measureText(cnt), y0 + 89f, paint);
        // Teclas.
        float kx0 = x0 + 24f, ky0 = y0 + 124f, kw = (cw - 48f) / 10f, kh = 50f;
        Locale br = new Locale("pt", "BR");
        for (int r = 0; r < KB_ROWS.length; r++) {
            for (int col = 0; col < KB_ROWS[r].length(); col++) {
                boolean on = r == kbRow && col == kbCol;
                float x = kx0 + col * kw, y = ky0 + r * kh;
                rect.set(x + 3f, y + 3f, x + kw - 3f, y + kh - 3f);
                paint.setColor(on ? accent : surface);
                shape(c, rect, 8f, 8f, paint);
                String k = String.valueOf(KB_ROWS[r].charAt(col));
                if (kbUpper) k = k.toUpperCase(br);
                paint.setTextSize(22f);
                paint.setColor(on ? onAccent : text);
                c.drawText(k, x + (kw - paint.measureText(k)) / 2f, y + 33f, paint);
            }
        }
        float aw = (cw - 48f) / KB_ACTIONS.length, ay = ky0 + KB_ROWS.length * kh;
        for (int a = 0; a < KB_ACTIONS.length; a++) {
            boolean on = kbRow == KB_ROWS.length && kbCol == a;
            float x = kx0 + a * aw;
            rect.set(x + 3f, ay + 3f, x + aw - 3f, ay + kh - 3f);
            paint.setColor(on ? accent : surface);
            shape(c, rect, 8f, 8f, paint);
            String k = KB_ACTIONS[a];
            if (a == 0 && kbUpper) k = "Minúsculas";
            paint.setTextSize(18f);
            paint.setColor(on ? onAccent : text);
            c.drawText(k, x + (aw - paint.measureText(k)) / 2f, ay + 32f, paint);
        }
    }

    /** START › Controles: o que cada botão faz no launcher e dentro dos jogos. */
    private static final String[][] CONTROLES_JOGO_ATALHOS = {
            {"#", "Dentro do jogo (RetroArch)"},
            {"SELECT + START", "Menu do jogo: salvar e carregar estado, sair"},
            {"SELECT + R2", "Salvar num espaço novo (aparece o aviso \u201cJogo salvo\u201d)"},
            {"SELECT + L2", "Carregar o save mais novo"},
            {"SELECT + X", "Avanço rápido enquanto estiver segurando"},
            {"Save / Load", "No menu: salva num espaço novo / carrega o mais novo"},
            {"Outro save", "Escolha na aba Salvos, com a foto de cada um"},
    };
    private static final String[][] CONTROLES_JOGO = {
            {"#", "Dentro do jogo (RetroArch)"},
            {"SELECT + START", "Menu do jogo: salvar e carregar estado, sair"},
            {"Segurar R2", "Avanço rápido enquanto estiver apertado"},
            {"Save / Load", "No menu: salva num espaço novo / carrega o mais novo"},
            {"Outro save", "Escolha na aba Salvos, com a foto de cada um"},
    };
    private static final String[][] CONTROLES_RESTO = {
            {"Ao sair", "Com \u201cContinuar de onde parou\u201d ligado, o jogo guarda onde você estava"},
            {"N64 e PSP", "Usam outros emuladores, com menus próprios"},
            {"#", "No launcher"},
            {"A / B", "Abrir ou jogar / voltar"},
            {"X", "Retomar do estado automático (Início Destaque: jogar do início)"},
            {"Y", "Favoritar"},
            {"SELECT", "Lista ou grade (no Início, vai para os Sistemas)"},
            {"R2", "Opções do jogo ou da coleção (ordem, coleções, fixar)"},
            {"L2", "Pula para a próxima letra"},
            {"L1 / R1", "Troca de aba"},
            {"START", "Este menu"},
    };

    private List<String[]> controles() {
        List<String[]> l = new ArrayList<String[]>();
        for (String[] r : host.atalhos() ? CONTROLES_JOGO_ATALHOS : CONTROLES_JOGO) l.add(r);
        for (String[] r : CONTROLES_RESTO) l.add(r);
        return l;
    }

    private void drawControls(Canvas c) {
        List<String[]> rows = controles();
        float rowH = Math.min(30f, (H - 44f - 90f) / rows.size()), cw = 860f, chh = 70f + rows.size() * rowH;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, 18f, 18f, paint);
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        c.drawText("Controles", x0 + 28f, y0 + 40f, paint);
        float y = y0 + 74f;
        for (String[] l : rows) {
            if (l[0].equals("#")) {
                paint.setTextSize(15f);
                paint.setFakeBoldText(true);
                paint.setColor(accent);
                c.drawText(l[1].toUpperCase(Locale.getDefault()), x0 + 28f, y, paint);
            } else {
                paint.setFakeBoldText(true);
                paint.setTextSize(16f);
                paint.setColor(text);
                c.drawText(l[0], x0 + 28f, y, paint);
                paint.setFakeBoldText(false);
                paint.setColor(text2);
                c.drawText(ellipsize(l[1], cw - 270f), x0 + 240f, y, paint);
            }
            paint.setFakeBoldText(false);
            y += rowH;
        }
    }

    private void drawInfo(Canvas c) {
        float rowH = 34f, cw = 760f, chh = 80f + info.size() * rowH;
        float x0 = (W - cw) / 2f, y0 = (H - 44f - chh) / 2f;
        rect.set(x0, y0, x0 + cw, y0 + chh);
        paint.setColor(panel);
        shape(c, rect, 18f, 18f, paint);
        paint.setTextSize(19f);
        paint.setFakeBoldText(true);
        paint.setColor(text);
        c.drawText("Informações do sistema", x0 + 28f, y0 + 40f, paint);
        paint.setFakeBoldText(false);
        float y = y0 + 76f;
        for (String[] l : info) {
            paint.setTextSize(16f);
            paint.setColor(text2);
            c.drawText(l[0], x0 + 28f, y, paint);
            paint.setTextSize(17f);
            paint.setColor(text);
            c.drawText(ellipsize(l[1], cw - 260f), x0 + 230f, y, paint);
            y += rowH;
        }
    }

    private void drawToast(Canvas c) {
        if (toast == null || SystemClock.uptimeMillis() > toastUntil) return;
        paint.setTextSize(18f);
        float tw = paint.measureText(toast);
        rect.set((W - tw) / 2f - 20f, H - 100f, (W + tw) / 2f + 20f, H - 62f);
        paint.setColor(surface);
        shape(c, rect, 19f, 19f, paint);
        paint.setColor(text);
        c.drawText(toast, (W - tw) / 2f, H - 75f, paint);
    }
}
