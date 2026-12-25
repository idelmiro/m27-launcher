package br.m27.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Abre um jogo com os mesmos intents do launcher de fábrica (libEngine.so do GameTemplate):
 *
 *  RETRO   com.emu/.browser.retroactivity.RetroActivityFuture -e ROM -e LIBRETRO -e CONFIGFILE -e SDCARD -e EXTERNAL
 *  PSP     com.emu/org.ppsspp.ppsspp.PpssppActivity -d file://ROM
 *  DC      com.flycast.emulator/com.reicast.emulator.NativeGLActivity -d ROM
 *  N64     org.mupen64plusae.v3.alpha/paulscode.android.mupen64plusae.SplashActivity -d file://ROM
 *
 * Antes de abrir, copia as configs de /sdcard/configs_<MODELO> como o GameTemplate faz.
 * Roda fora da thread de interface (usa su e copia arquivos).
 */
final class GameLauncher {

    private static final String TAG = "M27Launch";
    private static final String SD = "/sdcard";
    private static final String EMU_PKG = "com.emu";
    private static final String MUPEN_PKG = "org.mupen64plusae.v3.alpha";

    private final Context ctx;
    private final String model;

    GameLauncher(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.model = readModel();
    }

    String model() {
        return model;
    }

    /** Prepara e devolve o Intent; null se o emulador não estiver instalado. */
    Intent prepare(Library.Game game, boolean autoLoad, boolean autoSave, boolean claro, int slot, boolean atalhos)
            throws Exception {
        Systems.Sys sys = Systems.forFolder(game.system);
        if (sys == null) throw new Exception(L.f("Sistema sem emulador: %s", game.system));
        Intent it = new Intent(Intent.ACTION_VIEW);
        switch (sys.kind) {
            case RETRO: {
                requirePackage(EMU_PKG);
                String core = installCore(sys.coreFile());
                it.setComponent(new ComponentName(EMU_PKG, "com.emu.browser.retroactivity.RetroActivityFuture"));
                it.setAction(Intent.ACTION_MAIN);
                it.putExtra("ROM", game.path);
                it.putExtra("LIBRETRO", core);
                it.putExtra("CONFIGFILE", RetroConfig.prepare(sys.config, autoLoad, autoSave, claro, sys.width,
                        slot, atalhos));
                it.putExtra("SDCARD", SD);
                it.putExtra("EXTERNAL", SD + "/Android/data/" + EMU_PKG + "/files");
                break;
            }
            case PPSSPP:
                requirePackage(EMU_PKG);
                copyTree(configDir("PSP/SYSTEM"), new File(SD + "/PSP/SYSTEM"));
                it.setComponent(new ComponentName(EMU_PKG, "org.ppsspp.ppsspp.PpssppActivity"));
                it.setData(Uri.fromFile(new File(game.path)));
                break;
            case FLYCAST:
                requirePackage("com.flycast.emulator");
                copyFile(configDir("emu.cfg"), new File(SD + "/emu.cfg"));
                copyTree(configDir("mappings"), new File(SD + "/mappings"));
                it.setComponent(new ComponentName("com.flycast.emulator", "com.reicast.emulator.NativeGLActivity"));
                it.setData(Uri.parse(game.path));
                break;
            case MUPEN64:
                requirePackage(MUPEN_PKG);
                copyMupenPrefs();
                it.setComponent(new ComponentName(MUPEN_PKG, "paulscode.android.mupen64plusae.SplashActivity"));
                it.setData(Uri.fromFile(new File(game.path)));
                break;
            case DRASTIC:
                requirePackage("com.dsemu.drastic");
                it.setComponent(new ComponentName("com.dsemu.drastic", "com.dsemu.drastic.DraSticActivity"));
                it.setData(Uri.fromFile(new File(game.path)));
                break;
        }
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return it;
    }

    private void requirePackage(String pkg) throws Exception {
        try {
            ctx.getPackageManager().getApplicationInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new Exception(L.f("Emulador não instalado: %s", pkg));
        }
    }

    /** Core alternativo quando o preferido ainda não foi decifrado pelo app de fábrica. */
    private static final String[][] ALTERNATIVES = {
            {"fceumm_libretro_android.so", "nestopia_libretro_android.so"},
            {"fbalpha2012_libretro_android.so", "fbneo_libretro_android.so"},
            {"genesis_plus_gx_libretro_android.so", "picodrive_libretro_android.so"},
    };

    /**
     * O RetroArch embutido só carrega cores de /data/data/com.emu/cores/: o cartão é montado noexec
     * e os cores de /sdcard/cores vêm cifrados (o app de fábrica decifra quando abre um jogo).
     * O ajudante root marca em M27Launcher/cores/<core> os que já estão prontos lá.
     */
    private String installCore(String coreFile) throws Exception {
        File marks = new File(SD + "/M27Launcher/cores");
        String dir = "/data/data/" + EMU_PKG + "/cores/";
        if (new File(marks, coreFile).isFile()) return dir + coreFile;
        for (String[] alt : ALTERNATIVES) {
            if (alt[0].equals(coreFile) && new File(marks, alt[1]).isFile()) return dir + alt[1];
        }
        if (!marks.isDirectory()) return dir + coreFile;   // sem ajudante: tenta assim mesmo
        throw new Exception(L.f("O emulador deste console ainda não está pronto no aparelho (%s)",
                coreFile.replace("_libretro_android.so", "")));
    }

    /**
     * Mupen64Plus: imagem em 4:3 ocupando a altura toda, sem esticar para os lados. Só troca essa
     * opção nas preferências que o Mupen já usa (controles e o resto ficam como estão). As de
     * fábrica (n64res) nunca chegaram a ser copiadas: o su daqui não aceitava um comando com
     * argumentos, e elas mudariam os controles que hoje funcionam.
     */
    private void copyMupenPrefs() {
        String prefs = "/data/data/" + MUPEN_PKG + "/shared_prefs/" + MUPEN_PKG + "_preferences.xml";
        try {
            int uid = ctx.getPackageManager().getApplicationInfo(MUPEN_PKG, 0).uid;
            // sed para um temporário e cat de volta: o arquivo continua sendo do Mupen.
            String tmp = "/data/local/tmp/m27-mupen.xml";
            su("[ ! -f " + prefs + " ] || { /system/bin/busybox sed "
                    + "'s/name=\"displayScaling\">[^<]*</name=\"displayScaling\">original</' " + prefs + " > " + tmp
                    + " && cat " + tmp + " > " + prefs + " ; rm -f " + tmp
                    + " ; chown " + uid + ":" + uid + " " + prefs + " ; chmod 660 " + prefs + " ; }");
        } catch (Exception e) {
            Log.w(TAG, "falha ajustando o Mupen", e);
        }
    }

    /** /sdcard/configs_<MODELO>/<rel>, ou /sdcard/configs/<rel> se não existir. */
    private File configDir(String rel) {
        File f = new File(SD + "/configs_" + model + "/" + rel);
        return f.exists() ? f : new File(SD + "/configs/" + rel);
    }

    private static String readModel() {
        try {
            BufferedReader r = new BufferedReader(new FileReader("/system/etc/model"));
            String s = r.readLine();
            r.close();
            if (s != null && s.trim().length() > 0) return s.trim();
        } catch (Exception ignored) {
        }
        return "M27";
    }

    static boolean su(String cmd) {
        try {
            // Este su executa o argumento de -c como um programa só; com "0 sh -c" o shell interpreta.
            Process p = Runtime.getRuntime().exec(new String[]{"su", "0", "sh", "-c", cmd});
            int rc = p.waitFor();
            if (rc != 0) Log.w(TAG, "su saiu com " + rc + ": " + cmd);
            return rc == 0;
        } catch (Exception e) {
            Log.w(TAG, "su indisponível", e);
            return false;
        }
    }

    static void copyTree(File src, File dest) {
        if (src.isFile()) {
            copyFile(src, dest);
            return;
        }
        File[] list = src.listFiles();
        if (list == null) return;
        dest.mkdirs();
        for (File f : list) copyTree(f, new File(dest, f.getName()));
    }

    static void copyFile(File src, File dest) {
        if (!src.isFile()) return;
        try {
            File parent = dest.getParentFile();
            if (parent != null) parent.mkdirs();
            InputStream in = new FileInputStream(src);
            OutputStream out = new FileOutputStream(dest);
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            in.close();
            out.close();
        } catch (Exception e) {
            Log.w(TAG, "falha copiando " + src + " -> " + dest, e);
        }
    }
}
