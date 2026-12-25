package br.m27.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Idiomas do launcher. O texto em português fica no próprio código e serve de chave: L.t("Abrir").
 * Assim a escolha vale só aqui, sem mexer no idioma do Android. Texto sem tradução sai em português;
 * tools/conferir-idiomas.py acusa os que faltarem.
 */
final class L {

    static final int PT = 0, EN = 1, ES = 2;
    /** Cada idioma escrito nele mesmo. */
    static final String[] NOMES = {"Português", "English", "Español"};
    private static final String[] CODIGOS = {"pt", "en", "es"};
    private static final String PREF = "idioma";

    private static volatile int atual = PT;
    private static volatile Map<String, String> tabela = new HashMap<String, String>();

    private L() {}

    static int idioma() {
        return atual;
    }

    static Locale locale() {
        return atual == EN ? Locale.US : atual == ES ? new Locale("es") : new Locale("pt", "BR");
    }

    /**
     * Lê o idioma salvo. Devolve false se for preciso perguntar (primeira vez que o launcher abre).
     * Quem já usava uma versão sem idiomas tem outras preferências gravadas e segue em português.
     */
    static boolean carregar(SharedPreferences prefs) {
        String cod = prefs.getString(PREF, null);
        if (cod == null) {
            if (prefs.getAll().isEmpty()) {
                usar(PT);
                return false;
            }
            cod = CODIGOS[PT];
            prefs.edit().putString(PREF, cod).apply();
        }
        int i = PT;
        for (int k = 0; k < CODIGOS.length; k++) if (CODIGOS[k].equals(cod)) i = k;
        usar(i);
        return true;
    }

    static void escolher(Context ctx, int i) {
        ctx.getSharedPreferences("m27", Context.MODE_PRIVATE).edit().putString(PREF, CODIGOS[i]).apply();
        usar(i);
    }

    private static void usar(int i) {
        Map<String, String> m = new HashMap<String, String>();
        if (i != PT) for (String[] l : TEXTOS) m.put(l[0], l[i]);
        tabela = m;
        atual = i;
    }

    static String t(String pt) {
        String s = tabela.get(pt);
        return s != null ? s : pt;
    }

    /** Texto com valores: L.f("Espaço %d", 3). */
    static String f(String pt, Object... args) {
        return String.format(locale(), t(pt), args);
    }

    static String jogos(int n) {
        return n == 1 ? f("%d jogo", n) : f("%d jogos", n);
    }

    /** Gigabytes com uma casa: "14,1 GB" (ponto em inglês; 1 GB = 1000 MB). */
    static String gb(double gb) {
        String s = String.format(Locale.ROOT, "%.1f GB", gb);
        return atual == EN ? s : s.replace('.', ',');
    }

    /** {português, inglês, espanhol} */
    private static final String[][] TEXTOS = {
            // Abas
            {"Início", "Home", "Inicio"},
            {"Sistemas", "Systems", "Sistemas"},
            {"Favoritos", "Favorites", "Favoritos"},
            {"Coleções", "Collections", "Colecciones"},
            {"Salvos", "Saves", "Guardados"},
            {"%d jogo", "%d game", "%d juego"},
            {"%d jogos", "%d games", "%d juegos"},
            // Telas
            {"Últimos jogados", "Recently played", "Últimos jugados"},
            {"Só coleções", "Collections only", "Solo colecciones"},
            {"Nenhum jogo jogado ainda. SELECT abre os Sistemas; R1 leva aos Favoritos e às Coleções.",
                    "No games played yet. SELECT opens Systems; R1 goes to Favorites and Collections.",
                    "Aún no has jugado nada. SELECT abre Sistemas; R1 lleva a Favoritos y Colecciones."},
            {"Nenhum jogo das coleções encontrado. START › Jogos › Sistemas mostra › Todos os jogos.",
                    "No games from your collections found. START › Games › Systems shows › All games.",
                    "No se encontró ningún juego de las colecciones. START › Juegos › Sistemas muestra › Todos."},
            {"Nenhum jogo encontrado. Procurando de novo…", "No games found. Searching again…", "No se encontraron juegos. Buscando de nuevo…"},
            {"Pasta vazia.", "Empty folder.", "Carpeta vacía."},
            {"Nenhum favorito. Aperte Y sobre um jogo para marcar.", "No favorites. Press Y on a game to add it.",
                    "Sin favoritos. Pulsa Y sobre un juego para marcarlo."},
            {"Coleção vazia. Use R2 sobre um jogo para adicionar.", "Empty collection. Press R2 on a game to add it.",
                    "Colección vacía. Pulsa R2 sobre un juego para añadirlo."},
            {"Nenhum estado salvo ainda. No jogo, SELECT + START abre o menu para salvar.",
                    "No saves yet. In a game, SELECT + START opens the menu to save.",
                    "Aún no hay partidas guardadas. En el juego, SELECT + START abre el menú para guardar."},
            {"Estado salvo disponível", "Saved state available", "Partida guardada disponible"},
            {"Save automático de onde parou", "Autosave from where you left off", "Guardado automático de donde lo dejaste"},
            {"Último save: Espaço %d", "Last save: Slot %d", "Último guardado: Espacio %d"},
            {"Continuar", "Continue", "Continuar"},
            {"Jogar", "Play", "Jugar"},
            {"Jogar do início", "Play from start", "Jugar desde el inicio"},
            {"Sem capa", "No box art", "Sin carátula"},
            {"Nunca jogado", "Never played", "Nunca jugado"},
            {"Jogado por %s", "Played for %s", "Jugado %s"},
            {"Já jogado", "Played", "Ya jugado"},
            {"Último", "Latest", "Último"},
            {"Espaço %d", "Slot %d", "Espacio %d"},
            {"%d saves", "%d saves", "%d guardados"},
            {"▼ mais antigos", "▼ older", "▼ más antiguos"},
            {"▲ mais novos", "▲ newer", "▲ más recientes"},
            {"Carregando…", "Loading…", "Cargando…"},
            {"Abrindo…", "Opening…", "Abriendo…"},
            {"não existe", "not found", "no existe"},
            {"sem permissão", "no permission", "sin permiso"},
            {"ilegível", "unreadable", "ilegible"},
            {"%d pastas", "%d folders", "%d carpetas"},
            // Rodapé
            {"Digitar", "Type", "Escribir"},
            {"Apagar", "Delete", "Borrar"},
            {"Escolher", "Select", "Elegir"},
            {"Voltar", "Back", "Volver"},
            {"Ajustar", "Adjust", "Ajustar"},
            {"Salvar", "Save", "Guardar"},
            {"Cancelar", "Cancel", "Cancelar"},
            {"Abrir", "Open", "Abrir"},
            {"Mudar", "Change", "Cambiar"},
            {"Fechar", "Close", "Cerrar"},
            {"Carregar", "Load", "Cargar"},
            {"Criar", "Create", "Crear"},
            {"Opções", "Options", "Opciones"},
            {"Ver saves", "View saves", "Ver guardados"},
            {"Do início", "From start", "Desde el inicio"},
            {"Retomar", "Resume", "Retomar"},
            {"Menu", "Menu", "Menú"},
            // Avisos
            {"Este emulador tem o próprio menu de estados.", "This emulator has its own save menu.", "Este emulador tiene su propio menú de guardado."},
            {"Nenhum estado para retomar ainda.", "Nothing to resume yet.", "Aún no hay nada para retomar."},
            {"Adicionado aos favoritos", "Added to favorites", "Añadido a favoritos"},
            {"Removido dos favoritos", "Removed from favorites", "Quitado de favoritos"},
            {"Jogo salvo", "Game saved", "Partida guardada"},
            {"Jogo carregado", "Game loaded", "Partida cargada"},
            {"Espaço %d apagado", "Slot %d deleted", "Espacio %d borrado"},
            {"Aperte X de novo para apagar o espaço %d", "Press X again to delete slot %d", "Pulsa X otra vez para borrar el espacio %d"},
            {"Procurando jogos…", "Searching for games…", "Buscando juegos…"},
            {"Sem permissão para reiniciar: segure o botão de ligar.", "Can't restart: hold the power button.",
                    "Sin permiso para reiniciar: mantén pulsado el botón de encendido."},
            {"Sem permissão para desligar: segure o botão de ligar.", "Can't power off: hold the power button.",
                    "Sin permiso para apagar: mantén pulsado el botón de encendido."},
            {"Sistemas mostra só os jogos das coleções (%d)", "Systems shows only games in collections (%d)", "Sistemas muestra solo los juegos de las colecciones (%d)"},
            {"Sistemas mostra todos os jogos", "Systems shows all games", "Sistemas muestra todos los juegos"},
            {"Emulador não encontrado.", "Emulator not found.", "Emulador no encontrado."},
            {"O emulador recusou abrir o jogo.", "The emulator refused to open the game.", "El emulador no quiso abrir el juego."},
            {"Não foi possível abrir o jogo.", "Couldn't open the game.", "No se pudo abrir el juego."},
            {"Sistema sem emulador: %s", "No emulator for this system: %s", "Sistema sin emulador: %s"},
            {"Emulador não instalado: %s", "Emulator not installed: %s", "Emulador no instalado: %s"},
            {"O emulador deste console ainda não está pronto no aparelho (%s)", "The emulator for this system isn't ready on this device yet (%s)",
                    "El emulador de este sistema aún no está listo en la consola (%s)"},
            // Opções do jogo e coleções
            {"Adicionar à coleção…", "Add to collection…", "Añadir a una colección…"},
            {"Remover de “%s”", "Remove from “%s”", "Quitar de “%s”"},
            {"Tirar dos favoritos", "Remove from favorites", "Quitar de favoritos"},
            {"Adicionar aos favoritos", "Add to favorites", "Añadir a favoritos"},
            {"Ordenar por: %s  ›  %s", "Sort by: %s  ›  %s", "Ordenar por: %s  ›  %s"},
            {"Ordenado por %s", "Sorted by %s", "Ordenado por %s"},
            {"Nome", "Name", "Nombre"},
            {"Mais jogados", "Most played", "Más jugados"},
            {"Recentes", "Recent", "Recientes"},
            {"Adicionar a uma coleção", "Add to a collection", "Añadir a una colección"},
            {"+ Nova coleção…", "+ New collection…", "+ Nueva colección…"},
            {"+ Nova coleção", "+ New collection", "+ Nueva colección"},
            {"Desafixar do topo", "Unpin from top", "Desfijar del inicio"},
            {"Fixar no topo", "Pin to top", "Fijar al inicio"},
            {"Subir na ordem", "Move up", "Subir en el orden"},
            {"Descer na ordem", "Move down", "Bajar en el orden"},
            {"Renomear", "Rename", "Cambiar nombre"},
            {"Apagar coleção", "Delete collection", "Borrar colección"},
            {"Aperte A de novo para apagar", "Press A again to delete", "Pulsa A otra vez para borrar"},
            {"Removido de “%s”", "Removed from “%s”", "Quitado de “%s”"},
            {"Adicionado a “%s”", "Added to “%s”", "Añadido a “%s”"},
            {"Não consegui salvar a coleção.", "Couldn't save the collection.", "No se pudo guardar la colección."},
            {"Não consegui apagar a coleção.", "Couldn't delete the collection.", "No se pudo borrar la colección."},
            {"“%s” fixada no topo", "“%s” pinned to top", "“%s” fijada al inicio"},
            {"“%s” desafixada", "“%s” unpinned", "“%s” desfijada"},
            {"Coleção “%s” apagada (cópia em colecoes/.apagadas)", "Collection “%s” deleted (copy in colecoes/.apagadas)",
                    "Colección “%s” borrada (copia en colecoes/.apagadas)"},
            {"Nome da nova coleção", "New collection name", "Nombre de la nueva colección"},
            {"Novo nome da coleção", "New name for the collection", "Nuevo nombre de la colección"},
            {"Digite um nome para a coleção.", "Type a name for the collection.", "Escribe un nombre para la colección."},
            {"Já existe uma coleção com esse nome.", "A collection with that name already exists.", "Ya existe una colección con ese nombre."},
            {"Coleção renomeada para “%s”", "Collection renamed to “%s”", "Colección renombrada como “%s”"},
            {"Coleção “%s” criada com %s", "Collection “%s” created with %s", "Colección “%s” creada con %s"},
            {"Coleção “%s” criada. Use R2 sobre um jogo para adicionar.", "Collection “%s” created. Press R2 on a game to add it.",
                    "Colección “%s” creada. Pulsa R2 sobre un juego para añadirlo."},
            {"Maiúsculas", "Uppercase", "Mayúsculas"},
            {"Minúsculas", "Lowercase", "Minúsculas"},
            {"Espaço", "Space", "Espacio"},
            {"OK", "OK", "OK"},
            // Menu START
            {"Aparência", "Appearance", "Apariencia"},
            {"Jogos", "Games", "Juegos"},
            {"Sistema", "System", "Sistema"},
            {"Energia", "Power", "Energía"},
            {"DIAGNÓSTICO", "DIAGNOSTICS", "DIAGNÓSTICO"},
            {"Central rápida", "Quick panel", "Panel rápido"},
            {"Acampamento", "Campsite", "Campamento"},
            {"Idioma", "Language", "Idioma"},
            {"Informações do sistema", "System information", "Información del sistema"},
            {"Controles", "Controls", "Controles"},
            {"Estilo do Início", "Home style", "Estilo de Inicio"},
            {"Destaque", "Featured", "Destacado"},
            {"Fileira", "Row", "Fila"},
            {"Apagar a tela parado", "Turn off screen when idle", "Apagar pantalla inactiva"},
            {"Nunca", "Never", "Nunca"},
            {"Tema", "Theme", "Tema"},
            {"Clássico escuro", "Classic dark", "Clásico oscuro"},
            {"Clássico claro", "Classic light", "Clásico claro"},
            {"Sistemas mostra", "Systems shows", "Sistemas muestra"},
            {"Só as coleções", "Collections only", "Solo las colecciones"},
            {"Todos os jogos", "All games", "Todos los juegos"},
            {"Brilho", "Brightness", "Brillo"},
            {"Volume", "Volume", "Volumen"},
            {"%d de %d", "%d of %d", "%d de %d"},
            {"Continuar de onde parou", "Continue where you left off", "Continuar donde lo dejaste"},
            {"Atalhos de save no jogo", "In-game save shortcuts", "Atajos de guardado en el juego"},
            {"Ligado", "On", "Activado"},
            {"Desligado", "Off", "Desactivado"},
            {"LEDs dos analógicos", "Analog stick LEDs", "LED de los analógicos"},
            {"Ligados", "On", "Encendidos"},
            {"Desligados", "Off", "Apagados"},
            {"Transição", "Transition", "Transición"},
            {"Capa", "Box art", "Carátula"},
            {"Tela escura", "Dark screen", "Pantalla oscura"},
            {"Atualizar jogos", "Refresh games", "Actualizar juegos"},
            {"Reiniciar", "Restart", "Reiniciar"},
            {"Desligar", "Power off", "Apagar"},
            {"Aperte A de novo para reiniciar", "Press A again to restart", "Pulsa A otra vez para reiniciar"},
            {"Aperte A de novo para desligar", "Press A again to power off", "Pulsa A otra vez para apagar"},
            {"Continuar ligado", "Continue on", "Continuar activado"},
            {"Continuar desligado", "Continue off", "Continuar desactivado"},
            {"Bateria", "Battery", "Batería"},
            {"Carregando", "Charging", "Cargando"},
            // Data e hora
            {"Data e hora", "Date and time", "Fecha y hora"},
            {"Dia", "Day", "Día"},
            {"Mês", "Month", "Mes"},
            {"Ano", "Year", "Año"},
            {"Hora", "Hour", "Hora"},
            {"Min", "Min", "Min"},
            {"Fuso horário", "Time zone", "Zona horaria"},
            {"Sem bateria de relógio: depois de desligado, a hora volta de onde parou.",
                    "No clock battery: after power off, the time resumes from where it stopped.",
                    "Sin pila de reloj: al apagar, la hora sigue desde donde se detuvo."},
            {"Relógio acertado: %s", "Clock set: %s", "Reloj ajustado: %s"},
            {"Não consegui acertar o relógio.", "Couldn't set the clock.", "No se pudo ajustar el reloj."},
            // Informações do sistema
            {"Processador", "Processor", "Procesador"},
            {"Memória", "Memory", "Memoria"},
            {"Armazenamento", "Storage", "Almacenamiento"},
            {"Temperatura", "Temperature", "Temperatura"},
            {"Tempo ligado", "Uptime", "Tiempo encendida"},
            {"ADB pela USB", "ADB over USB", "ADB por USB"},
            {"carregando", "charging", "cargando"},
            {"%s em %d consoles", "%s on %d systems", "%s en %d consolas"},
            {"%d núcleo", "%d core", "%d núcleo"},
            {"%d núcleos", "%d cores", "%d núcleos"},
            {"%d MB em uso de %d MB", "%d MB used of %d MB", "%d MB en uso de %d MB"},
            {"%s livres de %s", "%s free of %s", "%s libres de %s"},
            {"sem sensor", "no sensor", "sin sensor"},
            {"rodando (pid %s)", "running (pid %s)", "activo (pid %s)"},
            {"parado", "stopped", "detenido"},
            {"Erro", "Error", "Error"},
            // Controles
            {"Dentro do jogo (RetroArch)", "In game (RetroArch)", "Dentro del juego (RetroArch)"},
            {"Menu do jogo: salvar e carregar estado, sair", "Game menu: save and load state, quit", "Menú del juego: guardar y cargar partida, salir"},
            {"Salvar num espaço novo (aparece o aviso “Jogo salvo”)", "Save to a new slot (“Game saved” appears)",
                    "Guardar en un espacio nuevo (aparece “Partida guardada”)"},
            {"Carregar o save mais novo", "Load the latest save", "Cargar el guardado más reciente"},
            {"Avanço rápido enquanto estiver segurando", "Fast forward while held", "Avance rápido mientras lo mantengas pulsado"},
            {"Avanço rápido enquanto estiver apertado", "Fast forward while held", "Avance rápido mientras lo mantengas pulsado"},
            {"No menu: salva num espaço novo / carrega o mais novo", "In the menu: saves to a new slot / loads the latest",
                    "En el menú: guarda en un espacio nuevo / carga el más reciente"},
            {"Outro save", "Another save", "Otro guardado"},
            {"Escolha na aba Salvos, com a foto de cada um", "Pick it in the Saves tab, each with its picture", "Elígelo en la pestaña Guardados, cada uno con su foto"},
            {"Segurar R2", "Hold R2", "Mantener R2"},
            {"Ao sair", "On exit", "Al salir"},
            {"Com “Continuar de onde parou” ligado, o jogo guarda onde você estava",
                    "With “Continue where you left off” on, the game keeps your place",
                    "Con “Continuar donde lo dejaste” activado, el juego guarda tu punto"},
            {"N64 e PSP", "N64 and PSP", "N64 y PSP"},
            {"Usam outros emuladores, com menus próprios", "Use other emulators, with their own menus", "Usan otros emuladores, con menús propios"},
            {"No launcher", "In the launcher", "En el launcher"},
            {"Abrir ou jogar / voltar", "Open or play / back", "Abrir o jugar / volver"},
            {"Retomar do estado automático (Início Destaque: jogar do início)", "Resume from autosave (Featured Home: play from start)",
                    "Retomar del guardado automático (Inicio Destacado: desde el inicio)"},
            {"Favoritar", "Add to or remove from favorites", "Marcar como favorito"},
            {"Lista ou grade (no Início, vai para os Sistemas)", "List or grid (on Home, goes to Systems)", "Lista o cuadrícula (en Inicio, va a Sistemas)"},
            {"Opções do jogo ou da coleção (ordem, coleções, fixar)", "Game or collection options (sort, collections, pin)",
                    "Opciones del juego o la colección (orden, colecciones, fijar)"},
            {"Pula para a próxima letra", "Jumps to the next letter", "Salta a la letra siguiente"},
            {"Troca de aba", "Switch tabs", "Cambia de pestaña"},
            {"Este menu", "This menu", "Este menú"},
            // Primeira vez: resultado da preparação do cartão
            {"Cartão pronto", "Card ready", "Tarjeta lista"},
            {"Cartão pronto: %s", "Card ready: %s", "Tarjeta lista: %s"},
            {"É o espaço para os seus jogos. Já pode copiá-los e jogar.", "That's the space for your games. You can copy them and play now.",
                    "Es el espacio para tus juegos. Ya puedes copiarlos y jugar."},
            {"O cartão não foi preparado por completo", "The card wasn't fully prepared", "La tarjeta no se preparó por completo"},
            {"O console funciona, mas a área de jogos ficou pequena (cerca de %s). Recomendamos gravar o cartão de novo.",
                    "The console works, but the space for games is small (about %s). We recommend writing the card again.",
                    "La consola funciona, pero el espacio para juegos quedó pequeño (unos %s). Recomendamos grabar la tarjeta de nuevo."},
    };
}
