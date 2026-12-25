package br.m27.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/** Tela inicial (HOME) do console. */
public class LauncherActivity extends Activity implements LauncherView.Host {

    private static final String TAG = "M27Launcher";

    private LauncherView view;
    private final Store store = new Store();
    private SaveWatcher saveWatcher;
    private final CollectionStore colls = new CollectionStore();
    /** true = Sistemas mostra só os jogos das coleções (quando existe alguma). */
    private boolean collectionMode = true;
    private volatile List<Library.SystemEntry> systems = new ArrayList<Library.SystemEntry>();
    private GameLauncher launcher;
    private boolean launching;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean chg = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            if (level >= 0 && scale > 0) view.setBattery(level * 100 / scale, chg);
        }
    };

    /** Recarrega quando um armazenamento é montado (no boot o launcher abre antes do cartão). */
    private final BroadcastReceiver mediaReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent i) {
            reload(Intent.ACTION_MEDIA_MOUNTED.equals(i.getAction()));
        }
    };

    private final android.os.Handler handler = new android.os.Handler();
    private int retries;
    private final Runnable retry = new Runnable() {
        @Override
        public void run() {
            reload();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        instance = this;
        super.onCreate(state);
        saveWatcher = new SaveWatcher(this);
        Diagnostics.installCrashLogger(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boolean temIdioma = L.carregar(prefs());   // antes de qualquer outra preferência ser gravada
        launcher = new GameLauncher(this);
        ensureTimeZone();
        collectionMode = prefs().getBoolean("colecao", true);
        // Reaplica a escolha dos LEDs (o GPIO volta ao padrão a cada boot).
        if (prefs().contains("leds_analogicos") && hasLeds()) applyLeds(prefs().getBoolean("leds_analogicos", true));
        view = new LauncherView(this, this);
        if (!temIdioma) view.askLanguage();
        getWindow().setFormat(android.graphics.PixelFormat.OPAQUE);
        setContentView(view);
        view.requestFocus();
        IntentFilter media = new IntentFilter();
        media.addAction(Intent.ACTION_MEDIA_MOUNTED);
        media.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
        media.addDataScheme("file");
        registerReceiver(mediaReceiver, media);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(mediaReceiver);
        handler.removeCallbacks(retry);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        launching = false;
        final String played = saveWatcher.romPath();
        saveWatcher.stop();
        if (played != null) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    RetroConfig.finishWork(played);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            view.refresh();
                        }
                    });
                }
            }).start();
        }
        view.setBusy(false);
        view.clearOpening();
        store.closeSession();
        hideSystemUi();
        retries = 0;
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        resumed = true;
        view.setBlank(false);
        wakeBacklight();   // por garantia: nunca deixar a luz apagada ao voltar
        poke();
        reload(true);
        checkPreparo();
        // Depois de um jogo: o ajudante libera os estados novos em até 4 s; aí a aba Salvos é
        // relida e os arquivos entram no índice do MTP (aparecem no PC pelo cabo).
        handler.removeCallbacks(afterGame);
        handler.postDelayed(afterGame, 8000);
    }

    static volatile LauncherActivity instance;

    private final Runnable afterGame = new Runnable() {
        @Override
        public void run() {
            view.refresh();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    PcFiles.publish(LauncherActivity.this, RetroConfig.STATES);
                }
            }, "m27-mtp").start();
        }
    };

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(batteryReceiver);
        resumed = false;
        handler.removeCallbacks(blankNow);
        if (view.isBlank()) {
            view.setBlank(false);
            wakeBacklight();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    /** Apertar Home de novo dentro do launcher não deve fazer nada estranho. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
    }

    @Override
    public void onBackPressed() {
        // Tela inicial: Voltar é tratado pela View e nunca fecha o launcher.
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        // Volume continua com o sistema.
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            // Tela apagada: o botão só acende, não faz mais nada.
            if (poke()) return true;
            return view.onKeyDown(code, event) || super.dispatchKeyEvent(event);
        }
        return true;
    }

    private void hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 19) {
            view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private void reload() {
        reload(false);
    }

    /** withCard: também roda o canal pelo cartão (diag.txt, cmd.sh, wifi.txt), depois de mostrar a lista. */
    private void reload(final boolean withCard) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                colls.load();
                RetroConfig.moveOrphans();
                final List<Library.SystemEntry> found = Library.scanSystems(filter());
                // Índice dos jogos de todas as coleções, para abrir cada uma sem varrer o cartão.
                java.util.Map<String, Library.Game> idx = new java.util.concurrent.ConcurrentHashMap<String, Library.Game>();
                Collection union = colls.union();
                if (union.size() > 0) {
                    List<Library.SystemEntry> cs = filter() != null ? found : Library.scanSystems(union);
                    for (Library.SystemEntry e : cs) {
                        for (Library.Game g : Library.listGames(e, union)) idx.put(Collection.keyOf(Collection.line(g)), g);
                    }
                }
                index = idx;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        store.load();
                        systems = found;
                        view.refresh();
                        // Lista vazia: tenta de novo a cada 3 s por até 1 minuto.
                        handler.removeCallbacks(retry);
                        if (found.isEmpty() && retries < 20) {
                            retries++;
                            handler.postDelayed(retry, 3000);
                        }
                    }
                });
                if (withCard) {
                    try {
                        Diagnostics.cardChannel(LauncherActivity.this);
                    } catch (Throwable t) {
                        Diagnostics.logError(LauncherActivity.this, "canal pelo cartão", t);
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            view.refresh();
                        }
                    });
                }
            }
        }, "m27-scan").start();
    }

    // ---------------------------------------------------------------- LauncherView.Host

    private volatile java.util.Map<String, Library.Game> index = new java.util.concurrent.ConcurrentHashMap<String, Library.Game>();

    @Override
    public List<Collection> collections() {
        return colls.all();
    }

    @Override
    public List<Library.Game> gamesOf(Collection c) {
        List<Library.Game> out = new ArrayList<Library.Game>();
        java.util.Map<String, Library.Game> idx = index;
        for (String l : new ArrayList<String>(c.lines)) {
            Library.Game g = idx.get(Collection.keyOf(l));
            if (g != null) out.add(g);
        }
        // "# ordem: lista" no cabeçalho mantém a ordem do arquivo (ranking); senão, alfabética.
        for (String h : c.header) if (h.toLowerCase(java.util.Locale.US).contains("ordem: lista")) return out;
        java.util.Collections.sort(out, new java.util.Comparator<Library.Game>() {
            @Override
            public int compare(Library.Game a, Library.Game b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    @Override
    public Collection createCollection(String name) {
        Collection c = colls.create(name);
        if (c != null) changed(false);
        return c;
    }

    @Override
    public Collection renameCollection(Collection c, String name) {
        Collection r = colls.rename(c, name);
        if (r != null) changed(false);
        return r;
    }

    @Override
    public boolean isPinned(Collection c) {
        return colls.isPinned(c);
    }

    @Override
    public boolean togglePin(Collection c) {
        boolean on = colls.togglePin(c);
        changed(false);
        return on;
    }

    @Override
    public void movePin(Collection c, int d) {
        colls.movePin(c, d);
        changed(false);
    }

    @Override
    public int ordem() {
        return prefs().getInt("ordem", 0);
    }

    @Override
    public void setOrdem(int o) {
        prefs().edit().putInt("ordem", o).apply();
    }

    @Override
    public int apagarMin() {
        return prefs().getInt("apagar_min", 5);
    }

    @Override
    public void setApagarMin(int min) {
        prefs().edit().putInt("apagar_min", min).apply();
        poke();
    }

    // ---- tela apagada por inatividade

    private static final String BL_POWER = "/sys/class/backlight/rk28_bl/bl_power";

    private final Runnable blankNow = new Runnable() {
        @Override
        public void run() {
            if (view == null || view.isBlank()) return;
            view.setBlank(true);
            // Desliga a luz da tela (o mesmo que o sistema faz ao apagar; nada é gravado).
            GameLauncher.su("echo 4 > " + BL_POWER);
        }
    };

    /** Qualquer botão: acende a tela (se apagada) e recomeça a contar. */
    private boolean poke() {
        boolean wasBlank = view != null && view.isBlank();
        if (wasBlank) {
            view.setBlank(false);
            wakeBacklight();
        }
        handler.removeCallbacks(blankNow);
        int min = apagarMin();
        if (min > 0 && resumed) handler.postDelayed(blankNow, min * 60000L);
        return wasBlank;
    }

    private void wakeBacklight() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                GameLauncher.su("echo 0 > " + BL_POWER);
            }
        }, "m27-luz").start();
    }

    private boolean resumed;

    @Override
    public boolean deleteCollection(Collection c) {
        boolean ok = colls.delete(c);
        if (ok) changed(true);
        return ok;
    }

    @Override
    public boolean addToCollection(Collection c, Library.Game g) {
        boolean ok = colls.add(c, g);
        if (ok) {
            index.put(Collection.keyOf(Collection.line(g)), g);
            changed(true);
        }
        return ok;
    }

    @Override
    public boolean removeFromCollection(Collection c, Library.Game g) {
        boolean ok = colls.remove(c, g);
        if (ok) changed(true);
        return ok;
    }

    /** Depois de mexer nas coleções: põe os arquivos no índice do MTP e, se o filtro mudou, relê os Sistemas. */
    private void changed(boolean filterChanged) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                PcFiles.publish(LauncherActivity.this, CollectionStore.DIR);
            }
        }, "m27-mtp").start();
        if (filterChanged && collectionMode) reload();
    }

    @Override
    public boolean isRetro(Library.Game g) {
        Systems.Sys sys = Systems.forFolder(g.system);
        return sys != null && sys.kind == Systems.Kind.RETRO;
    }

    // ---- primeira vez

    private static final String PREPARO_VISTO = "preparo_visto";

    @Override
    public void languageChosen() {
        checkPreparo();
    }

    @Override
    public void avisoClosed() {
        prefs().edit().putBoolean(PREPARO_VISTO, true).apply();
    }

    /** Uma única vez, depois do idioma: como terminou a preparação do cartão da imagem pronta. */
    private void checkPreparo() {
        if (view.askingLanguage() || prefs().getBoolean(PREPARO_VISTO, false)) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Preparo p = Preparo.ler();
                if (p == null) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!prefs().getBoolean(PREPARO_VISTO, false)) view.showAviso(p);
                    }
                });
            }
        }, "m27-preparo").start();
    }

    // ---- preferências (menu do START)

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences("m27", MODE_PRIVATE);
    }

    @Override
    public boolean claro() {
        return prefs().getBoolean("claro", false);
    }

    /** Tema do launcher (Theme.CLASSICO…ORBE); "claro" fica em dia para o menu do RetroArch. */
    @Override
    public int tema() {
        return prefs().getInt("tema", prefs().getBoolean("claro", false) ? Theme.CLARO : Theme.CLASSICO);
    }

    @Override
    public void setTema(int t) {
        prefs().edit().putInt("tema", t).putBoolean("claro", t == Theme.CLARO).apply();
    }

    @Override
    public boolean continuar() {
        return prefs().getBoolean("continuar", true);
    }

    @Override
    public void setContinuar(boolean on) {
        prefs().edit().putBoolean("continuar", on).apply();
    }

    // ---- LEDs dos analógicos
    // A fábrica (GameTemplate, métodos readled/writeled) liga e desliga os LEDs das alavancas pelo
    // GPIO 169 (GPIO0_B1), exportado pelo kernel como saída. É uma linha só: liga/desliga, sem cor.
    static final String LED_GPIO = "/sys/class/gpio/gpio169/value";
    /** Valor do GPIO com os LEDs acesos (a confirmar olhando o aparelho). */
    static final String LED_ON = "1";

    @Override
    public boolean hasLeds() {
        return new java.io.File(LED_GPIO).exists();
    }

    @Override
    public boolean leds() {
        if (prefs().contains("leds_analogicos")) return prefs().getBoolean("leds_analogicos", true);
        return LED_ON.equals(readLedGpio());
    }

    @Override
    public void setLeds(boolean on) {
        prefs().edit().putBoolean("leds_analogicos", on).apply();
        applyLeds(on);
    }

    private static String readLedGpio() {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(LED_GPIO));
            try {
                String l = r.readLine();
                return l == null ? "" : l.trim();
            } finally {
                r.close();
            }
        } catch (Exception e) {
            return "";
        }
    }

    private void applyLeds(final boolean on) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String v = on ? LED_ON : ("1".equals(LED_ON) ? "0" : "1");
                GameLauncher.su("echo " + v + " > " + LED_GPIO);
            }
        }).start();
    }

    @Override
    public boolean atalhos() {
        return prefs().getBoolean("atalhos_estado", true);
    }

    @Override
    public void setAtalhos(boolean on) {
        prefs().edit().putBoolean("atalhos_estado", on).apply();
    }

    @Override
    public int transicao() {
        return prefs().getInt("transicao", 0);
    }

    @Override
    public void setTransicao(int t) {
        prefs().edit().putInt("transicao", t).apply();
    }

    /** Arquivo onde o ajudante de boot guarda a última hora conhecida (o M27 não tem relógio com bateria). */
    static final String HORA = "/data/local/m27-hora.txt";

    @Override
    public String timeZoneId() {
        return java.util.TimeZone.getDefault().getID();
    }

    private void applyTimeZone(String tz) {
        if (tz.equals(java.util.TimeZone.getDefault().getID())) return;
        try {
            ((android.app.AlarmManager) getSystemService(ALARM_SERVICE)).setTimeZone(tz);
        } catch (Throwable t) {
            Log.w(TAG, "setTimeZone sem permissão, indo por root", t);
            GameLauncher.su("setprop persist.sys.timezone " + tz);
        }
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(tz));
    }

    /** Sem fuso definido o console fica em GMT: usa o horário de Brasília. */
    private void ensureTimeZone() {
        String id = java.util.TimeZone.getDefault().getID();
        if (id.equals("GMT") || id.equals("UTC") || id.startsWith("Etc/")) applyTimeZone(LauncherView.FUSOS[0][0]);
    }

    @Override
    public boolean setClock(int year, int month, int day, int hour, int minute, String tz) {
        applyTimeZone(tz);
        java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone(tz));
        cal.clear();
        cal.set(year, month - 1, day, hour, minute, 0);
        long ms = cal.getTimeInMillis();
        java.text.SimpleDateFormat utc = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US);
        utc.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String s = utc.format(new java.util.Date(ms));
        boolean ok;
        try {
            ((android.app.AlarmManager) getSystemService(ALARM_SERVICE)).setTime(ms);
            ok = Math.abs(System.currentTimeMillis() - ms) < 60000;
        } catch (Throwable t) {
            Log.w(TAG, "setTime sem permissão, indo por root", t);
            ok = false;
        }
        if (!ok) ok = GameLauncher.su("/system/bin/busybox date -u -s '" + s + "'")
                && Math.abs(System.currentTimeMillis() - ms) < 60000;
        // Guarda já, para o ajudante restaurar no próximo boot.
        if (ok) GameLauncher.su("echo '" + s + "' > " + HORA);
        return ok;
    }

    /**
     * Brilho em 10 níveis, do mais escuro (1) ao mais claro (10). O valor vai direto para o PWM do
     * backlight (rk28_bl), que no M27 é invertido: valor maior deixa a tela MAIS ESCURA, e abaixo de
     * ~40 o driver apaga a tela. Por isso os níveis ficam na faixa segura 185 (escuro) a 45 (claro);
     * o de fábrica (80) é o nível 8.
     */
    static final int[] BRILHO = {185, 170, 155, 140, 125, 110, 95, 80, 60, 45};

    @Override
    public int brightness() {
        int v = 80;
        try {
            v = android.provider.Settings.System.getInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS);
        } catch (Exception ignored) {
        }
        int best = 0;
        for (int i = 1; i < BRILHO.length; i++) {
            if (Math.abs(BRILHO[i] - v) < Math.abs(BRILHO[best] - v)) best = i;
        }
        return best + 1;
    }

    @Override
    public void setBrightness(int level) {
        int v = BRILHO[Math.max(1, Math.min(BRILHO.length, level)) - 1];
        try {
            android.provider.Settings.System.putInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            android.provider.Settings.System.putInt(getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, v);
        } catch (Exception e) {
            Log.w(TAG, "brilho", e);
        }
        // Sem brilho próprio na janela: o do sistema vale no launcher e nos jogos.
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    private android.media.AudioManager audio() {
        return (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
    }

    @Override
    public int volume() {
        return audio().getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
    }

    @Override
    public int volumeMax() {
        return audio().getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
    }

    @Override
    public void setVolume(int v) {
        audio().setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0);
    }

    @Override
    public void rescan() {
        retries = 0;
        reload();
    }

    @Override
    public List<String[]> sysInfo() {
        int games = 0;
        for (Library.SystemEntry e : systems) games += e.count;
        try {
            return SysInfo.lines(this, view.battery(), view.charging(), games, systems.size());
        } catch (Throwable t) {
            Diagnostics.logError(this, "informações", t);
            List<String[]> l = new ArrayList<String[]>();
            l.add(new String[]{L.t("Erro"), String.valueOf(t)});
            return l;
        }
    }

    /** Precisa estar em /system/priv-app (permissão REBOOT). */
    @Override
    public void reboot() {
        try {
            ((android.os.PowerManager) getSystemService(POWER_SERVICE)).reboot(null);
        } catch (Throwable t) {
            Diagnostics.logError(this, "reiniciar", t);
            view.toast(L.t("Sem permissão para reiniciar: segure o botão de ligar."));
        }
    }

    /** Precisa estar em /system/priv-app (permissão SHUTDOWN). */
    @Override
    public void shutdown() {
        try {
            Intent it = new Intent("android.intent.action.ACTION_REQUEST_SHUTDOWN");
            it.putExtra("android.intent.extra.KEY_CONFIRM", false);
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
        } catch (Throwable t) {
            Diagnostics.logError(this, "desligar", t);
            view.toast(L.t("Sem permissão para desligar: segure o botão de ligar."));
        }
    }

    @Override
    public Collection filter() {
        return collectionMode && !colls.isEmpty() ? colls.union() : null;
    }

    @Override
    public boolean hasCollection() {
        return !colls.isEmpty();
    }

    @Override
    public void toggleCollection() {
        collectionMode = !collectionMode;
        prefs().edit().putBoolean("colecao", collectionMode).apply();
        view.toast(collectionMode ? L.f("Sistemas mostra só os jogos das coleções (%d)", colls.union().size()) : L.t("Sistemas mostra todos os jogos"));
        reload();
    }

    @Override
    public List<Library.SystemEntry> systems() {
        return systems;
    }

    @Override
    public Store store() {
        return store;
    }

    @Override
    public void launch(final Library.Game game, final int mode) {
        if (launching) return;
        launching = true;
        view.setBusy(true);
        view.showOpening(game);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Intent it = null;
                String error = null;
                try {
                    boolean auto;
                    int slot;
                    // O RetroArch usa o espaço de trabalho (cópia do save mais novo); cada save dele
                    // vira um espaço novo (SaveWatcher).
                    slot = RetroConfig.WORK;
                    if (isRetro(game)) RetroConfig.prepareWork(game.path);
                    if (mode >= LauncherView.SLOT_BASE) {
                        auto = RetroConfig.useSlot(game.path, mode - LauncherView.SLOT_BASE);
                    } else {
                        auto = mode == LauncherView.RESUME || (mode != LauncherView.FRESH && continuar());
                    }
                    it = launcher.prepare(game, auto, continuar(), claro(), slot, atalhos());
                } catch (Exception e) {
                    Log.w(TAG, "falha preparando " + game.path, e);
                    error = e.getMessage();
                }
                final Intent fit = it;
                final String ferr = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fit != null) {
                            try {
                                startActivity(fit);
                                if (isRetro(game)) saveWatcher.start(game, view.popupStyle());
                                store.addHistory(game);
                                store.startSession(game);
                                return;
                            } catch (ActivityNotFoundException e) {
                                Log.w(TAG, "emulador não encontrado", e);
                                fail(L.t("Emulador não encontrado."));
                                return;
                            } catch (SecurityException e) {
                                Log.w(TAG, "sem permissão para abrir", e);
                                fail(L.t("O emulador recusou abrir o jogo."));
                                return;
                            }
                        }
                        fail(ferr != null ? ferr : L.t("Não foi possível abrir o jogo."));
                    }
                });
            }
        }, "m27-launch").start();
    }

    private void fail(String msg) {
        launching = false;
        view.clearOpening();
        view.setBusy(false);
        view.toast(msg);
    }
}
