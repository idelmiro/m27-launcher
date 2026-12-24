package br.m27.launcher;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Tabela pasta de ROMs -> emulador, no mesmo esquema do launcher de fábrica (GameTemplate).
 * As pastas são as de /sdcard/roms/<PASTA>. Os cores são os de /sdcard/cores.
 */
final class Systems {

    /** Como o jogo é aberto. */
    enum Kind { RETRO, PPSSPP, FLYCAST, MUPEN64, DRASTIC }

    static final class Sys {
        final String folder;
        final String label;
        final Kind kind;
        /** Nome base do core libretro (sem _libretro_android.so); só para RETRO. */
        final String core;
        /** Arquivo de configuração do RetroArch embutido; só para RETRO. */
        final String config;
        /**
         * Largura da imagem do jogo na tela de 1024x600, ocupando a altura toda com a proporção do
         * console (barras pretas dos lados). 0 = a proporção que o core informar (arcade, que tem
         * jogos verticais).
         */
        int width;

        Sys(String folder, String label, Kind kind, String core, String config) {
            this.folder = folder;
            this.label = label;
            this.kind = kind;
            this.core = core;
            this.config = config;
        }

        String coreFile() {
            return core + "_libretro_android.so";
        }
    }

    static final String ZIP_CFG = "/system/res/zip.cfg";
    static final String PSX_CFG = "/system/res/psxzip.cfg";

    private static final Map<String, Sys> TABLE = new LinkedHashMap<String, Sys>();

    // Larguras para 600 px de altura.
    private static final int W4_3 = 800, W10_9 = 667, W3_2 = 900, W20_19 = 632, W14_9 = 933, CORE = 0;

    private static void retro(String folder, String label, String core, int width) {
        Sys s = new Sys(folder, label, Kind.RETRO, core, ZIP_CFG);
        s.width = width;
        TABLE.put(folder, s);
    }

    private static void other(String folder, String label, Kind kind) {
        TABLE.put(folder, new Sys(folder, label, kind, null, null));
    }

    static {
        // Cores como o app de fábrica usa (são os que ele decifra em /data/data/com.emu/cores).
        retro("FC", "Famicom", "nestopia", W4_3);
        retro("NES", "NES", "nestopia", W4_3);
        retro("NESH", "NES (hacks)", "nestopia", W4_3);
        retro("SFC", "Super Famicom", "snes9x", W4_3);
        retro("SNES", "Super Nintendo", "snes9x", W4_3);
        retro("GB", "Game Boy", "mgba", W10_9);
        retro("GBC", "Game Boy Color", "mgba", W10_9);
        retro("GBA", "Game Boy Advance", "mgba", W3_2);
        retro("GBAH", "GBA (hacks)", "mgba", W3_2);
        retro("GENESIS", "Genesis", "genesis_plus_gx", W4_3);
        retro("GENH", "Genesis (hacks)", "genesis_plus_gx", W4_3);
        retro("MEGADRIVE", "Mega Drive", "genesis_plus_gx", W4_3);
        retro("MASTERSYSTEM", "Master System", "genesis_plus_gx", W4_3);
        retro("GAMEGEAR", "Game Gear", "genesis_plus_gx", W10_9);
        retro("PCENGINE", "PC Engine", "mednafen_pce_fast", W4_3);
        retro("PCENGINECD", "PC Engine CD", "mednafen_pce_fast", W4_3);
        retro("NGP", "Neo Geo Pocket", "mednafen_ngp", W20_19);
        retro("NGPC", "Neo Geo Pocket Color", "mednafen_ngp", W20_19);
        retro("WONDERSWAN", "WonderSwan", "mednafen_wswan", W14_9);
        retro("WONDERSWANCOLOR", "WonderSwan Color", "mednafen_wswan", W14_9);
        retro("ATARI2600", "Atari 2600", "stella", W4_3);
        retro("ATARI5200", "Atari 5200", "a5200", W4_3);
        retro("ATARI7800", "Atari 7800", "prosystem", W4_3);
        retro("ATARILYNX", "Atari Lynx", "handy", 941);
        retro("ARCADE", "Arcade", "fbalpha2012", CORE);
        retro("FBNEO", "FinalBurn Neo", "fbalpha2012", CORE);
        retro("CPS1", "CPS1", "fbalpha2012", CORE);
        retro("CPS2", "CPS2", "fbalpha2012", CORE);
        retro("CPS3", "CPS3", "mame2016", CORE);
        retro("MAME", "MAME", "mame2003_plus", CORE);
        retro("DOS", "DOS", "dosbox_pure", W4_3);
        retro("NDS", "Nintendo DS", "desmume2015", 400);
        Sys psx = new Sys("PSX", "PlayStation", Kind.RETRO, "pcsx_rearmed", PSX_CFG);
        psx.width = W4_3;
        TABLE.put("PSX", psx);
        other("PSP", "PSP", Kind.PPSSPP);
        other("DREAMCAST", "Dreamcast", Kind.FLYCAST);
        other("N64", "Nintendo 64", Kind.MUPEN64);
    }

    static Sys forFolder(String folder) {
        return TABLE.get(folder.toUpperCase(Locale.US));
    }

    private Systems() {}
}
