package br.m27.launcher;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Resultado da preparação do cartão no primeiro boot da imagem pronta. O script da imagem grava
 * linhas chave=valor: estado=preparando|pronto|falhou, tentativa=1..3 e, só com pronto, area_mb.
 */
final class Preparo {

    static final String ARQUIVO = "/data/local/m27-preparo.txt";

    final boolean falhou;
    /** Tamanho da área de jogos em MiB (0 = não informado). */
    final long areaMb;

    private Preparo(boolean falhou, long areaMb) {
        this.falhou = falhou;
        this.areaMb = areaMb;
    }

    /** null se não houver nada a avisar (sem arquivo, ou ainda preparando). Fora da thread da interface: pode usar su. */
    static Preparo ler() {
        File f = new File(ARQUIVO);
        File pasta = f.getParentFile();
        // Sem acesso à pasta não dá para saber se o arquivo existe: aí pergunta como root.
        if (!f.exists() && pasta.canExecute()) return null;
        Process p = null;
        try {
            InputStream in;
            if (f.canRead()) {
                in = new FileInputStream(f);
            } else {
                p = Runtime.getRuntime().exec(new String[]{"su", "0", "sh", "-c", "cat " + ARQUIVO + " 2>/dev/null"});
                in = p.getInputStream();
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            try {
                return interpretar(r);
            } finally {
                r.close();
            }
        } catch (Exception e) {
            Log.w("M27Preparo", "falha lendo " + ARQUIVO, e);
            return null;
        } finally {
            if (p != null) p.destroy();
        }
    }

    static Preparo interpretar(BufferedReader r) throws java.io.IOException {
        String estado = "", linha;
        long area = 0;
        while ((linha = r.readLine()) != null) {
            int eq = linha.indexOf('=');
            if (eq <= 0) continue;
            String k = linha.substring(0, eq).trim(), v = linha.substring(eq + 1).trim();
            if (k.equals("estado")) estado = v;
            else if (k.equals("area_mb")) {
                try {
                    area = Long.parseLong(v);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (estado.equals("falhou")) return new Preparo(true, area);
        return estado.equals("pronto") ? new Preparo(false, area) : null;
    }
}
