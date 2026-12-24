package br.m27.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Índice do MTP (transferência de arquivos pelo cabo). O PC só vê o que está no banco do
 * MediaProvider: o que é copiado pelo PC entra sozinho, o que o console cria (estados salvos)
 * precisa ser avisado aqui. Falhas são ignoradas: o índice é só para o PC.
 */
final class PcFiles {
    private PcFiles() {}

    private static final Uri FILES = MediaStore.Files.getContentUri("external");

    /** Põe no índice os arquivos da pasta (e subpastas) que ainda não estão lá. */
    static void publish(Context ctx, File dir) {
        try {
            List<String> paths = new ArrayList<String>();
            collect(dir, paths);
            if (paths.isEmpty()) return;
            List<String> missing = new ArrayList<String>();
            ContentResolver cr = ctx.getContentResolver();
            for (String p : paths) {
                android.database.Cursor c = cr.query(FILES, new String[]{"_id"}, "_data=?", new String[]{p}, null);
                boolean known = c != null && c.getCount() > 0;
                if (c != null) c.close();
                if (!known) missing.add(p);
            }
            android.util.Log.i("M27Mtp", paths.size() + " arquivos em " + dir + ", " + missing.size() + " fora do índice");
            if (!missing.isEmpty()) {
                MediaScannerConnection.scanFile(ctx, missing.toArray(new String[missing.size()]), null, null);
            }
        } catch (Throwable t) {
            Diagnostics.logError(ctx, "índice do MTP", t);
        }
    }

    /** Tira do índice arquivos apagados pelo launcher. */
    static void forget(File... files) {
        Context ctx = LauncherActivity.instance;
        if (ctx == null) return;
        try {
            for (File f : files) {
                ctx.getContentResolver().delete(FILES, "_data=?", new String[]{real(f)});
            }
        } catch (Throwable ignored) {
        }
    }

    /** /sdcard é um link para /mnt/internal_sd, que é o caminho que o índice usa. */
    private static String real(File f) {
        try {
            return f.getCanonicalPath();
        } catch (Exception e) {
            return f.getAbsolutePath();
        }
    }

    private static void collect(File f, List<String> out) {
        File[] list = f.listFiles();
        if (list == null) return;
        for (File c : list) {
            if (c.getName().startsWith(".")) continue;
            if (c.isDirectory()) {
                out.add(real(c));
                collect(c, out);
            } else {
                out.add(real(c));
            }
        }
    }
}
