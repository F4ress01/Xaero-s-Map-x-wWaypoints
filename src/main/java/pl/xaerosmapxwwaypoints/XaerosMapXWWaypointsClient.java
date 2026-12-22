package pl.xaerosmapxwwaypoints;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xaero.common.XaeroMinimapSession;
import xaero.common.minimap.waypoints.Waypoint;
import xaero.common.minimap.waypoints.WaypointSet;
import xaero.common.minimap.waypoints.WaypointWorld;
import xaero.common.minimap.waypoints.WaypointsManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Główna klasa kliencka moda Xaero's Map x wWaypoints.
 *
 * Architektura:
 * 1. Nie ingeruje w plik .jar modu wWaypoints (licencja All Rights Reserved).
 * 2. Wątek daemon (WatchService) nasłuchuje zmian w plikach JSON zapisywanych na dysku.
 * 3. Debounce (350 ms) zabezpiecza przed odczytem w połowie zapisu pliku.
 * 4. Aktualizacja struktur Xaero zawsze odbywa się na głównym wątku gry przez MinecraftClient.getInstance().execute(...).
 * 5. Synchronizowane punkty otrzymują prefiks "[wWP] ", dzięki czemu ręczne waypointy gracza pozostają nietknięte.
 *
 * UWAGA KOMPILACYJNA (Xaero 25.3.2_Fabric_1.21.11):
 * W zależności od konkretnej wersji Xaero's Minimap niektóre pakiety/metody mogą być przeniesione
 * (np. WaypointWorld / WaypointsManager / saveWaypoints). Po pobraniu zależności przez Gradle
 * sprawdź podpowiedzi IDE na liniach oznaczonych komentarzem "DO WERYFIKACJI W IDE".
 */
public class XaerosMapXWWaypointsClient implements ClientModInitializer {

    public static final String MOD_ID = "xaeros_map_x_wwaypoints";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // =========================================================================
    // KONFIGURACJA — DOSTOSUJ W RAZIE POTRZEBY
    // =========================================================================

    /** Unikalny prefiks odróżniający waypointy z wWaypoints od ręcznych waypointów gracza. */
    private static final String WAYPOINT_PREFIX = "[wWP] ";

    /** Foldery względne (w katalogu instancji gry), w których szukamy plików JSON z wWaypoints. */
    private static final List<String> WATCH_DIR_CANDIDATES = List.of("config/wwaypoints", "wwaypoints");

    /** Czas oczekiwania po zdarzeniu plikowym przed parsowaniem (ms), aby plik zdążył się zapisać. */
    private static final long DEBOUNCE_MILLIS = 350L;

    /** Domyślny indeks koloru w palecie Xaero (0–15). 10 = zielony. */
    private static final int DEFAULT_XAERO_COLOR = 10;

    /** Maksymalna liczba prób odczytu zablokowanego lub częściowo zapisanego pliku JSON. */
    private static final int MAX_READ_RETRIES = 3;

    // =========================================================================
    // MAPOWANIE KLUCZY JSON — DOSTOSUJ PO SPRAWDZENIU PLIKU ZAPISU wWaypoints
    // =========================================================================

    /**
     * Jeśli główny element pliku JSON jest obiektem, a nie tablicą, szukamy tablicy pod jednym
     * z poniższych kluczy (np. { "waypoints": [ ... ] }).
     */
    private static final List<String> JSON_ARRAY_KEYS = List.of("waypoints", "points", "data", "list", "items");

    /** Klucz nazwy punktu (alternatywnie w parserze sprawdzane są też "label" oraz "title"). */
    private static final String KEY_NAME = "name";

    /** Klucze współrzędnych (obsługiwane zarówno jako osobne pola x/y/z, jak i zagnieżdżony obiekt "pos"/"coords"/"position"). */
    private static final String KEY_X = "x";
    private static final String KEY_Y = "y";
    private static final String KEY_Z = "z";

    /** Klucz wymiaru (np. "minecraft:overworld", "overworld", "the_nether", "the_end"). */
    private static final String KEY_DIMENSION = "dimension";

    /** Opcjonalny klucz widoczności / aktywności punktu (boolean). */
    private static final String KEY_ENABLED = "enabled";

    /** Opcjonalny klucz koloru punktu (indeks 0–15). */
    private static final String KEY_COLOR = "color";

    // =========================================================================
    // STAN WĄTKÓW I WATCHERA
    // =========================================================================

    private final AtomicBoolean running = new AtomicBoolean(false);
    private WatchService watchService;
    private Thread watcherThread;
    private ScheduledExecutorService debounceExecutor;
    private ScheduledFuture<?> pendingSyncTask;
    private final Map<WatchKey, Path> registeredDirs = Collections.synchronizedMap(new HashMap<>());
    private volatile List<Path> watchedRoots = List.of();

    @Override
    public void onInitializeClient() {
        LOGGER.info("[{}] Inicjalizacja moda Xaero's Map x wWaypoints...", MOD_ID);

        MinecraftClient client = MinecraftClient.getInstance();
        Path runDir = client.runDirectory.toPath().toAbsolutePath().normalize();
        this.watchedRoots = resolveWatchRoots(runDir);

        startWatcherDaemon();

        // Pierwsza synchronizacja od razu po wejściu do świata (gdy sesja Xaero jest już aktywna)
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> {
            scheduleFullSync("dołączenie do świata");
        });

        // Bezpieczne zamknięcie wątku daemon i WatchService przy zamykaniu gry
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> stopWatcherDaemon());
    }

    /**
     * Wyznacza listę istniejących (lub domyślnych) katalogów do obserwacji.
     */
    private List<Path> resolveWatchRoots(Path runDir) {
        List<Path> roots = new ArrayList<>();
        for (String candidate : WATCH_DIR_CANDIDATES) {
            Path resolved = runDir.resolve(candidate).normalize();
            roots.add(resolved);
            if (!Files.exists(resolved)) {
                LOGGER.info("[{}] Katalog {} jeszcze nie istnieje — zostanie podpięty automatycznie po utworzeniu.",
                        MOD_ID, resolved);
            }
        }
        return List.copyOf(roots);
    }

    private void startWatcherDaemon() {
        if (!running.compareAndSet(false, true)) {
            return;
        }

        this.debounceExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread t = new Thread(runnable, "xaeros-map-x-wwaypoints-debounce");
            t.setDaemon(true);
            return t;
        });

        this.watcherThread = new Thread(this::runWatchLoop, "xaeros-map-x-wwaypoints-watcher");
        this.watcherThread.setDaemon(true); // Wątek daemon — nie blokuje zamknięcia JVM
        this.watcherThread.start();
    }

    private void stopWatcherDaemon() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        LOGGER.info("[{}] Zatrzymywanie obserwatora plików wWaypoints...", MOD_ID);

        if (pendingSyncTask != null) {
            pendingSyncTask.cancel(false);
        }
        if (debounceExecutor != null) {
            debounceExecutor.shutdownNow();
        }
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException e) {
                LOGGER.debug("[{}] Błąd podczas zamykania WatchService: {}", MOD_ID, e.getMessage());
            }
        }
        if (watcherThread != null) {
            watcherThread.interrupt();
        }
    }

    /**
     * Główna pętla nasłuchu Java NIO WatchService w tle.
     * Rejestruje katalogi rekurencyjnie (na wypadek podfolderów dla poszczególnych światów/serwerów).
     */
    private void runWatchLoop() {
        try {
            this.watchService = FileSystems.getDefault().newWatchService();

            // Zarejestruj wszystkie istniejące katalogi bazowe oraz ich podkatalogi
            registerAvailableRoots();

            // Jeśli żaden katalog jeszcze nie istnieje, czekaj okresowo i próbuj ponownie
            while (running.get() && registeredDirs.isEmpty()) {
                Thread.sleep(2000L);
                registerAvailableRoots();
            }

            while (running.get()) {
                WatchKey key;
                try {
                    // Czekaj na zdarzenie systemowe (lub co 5 s doskanuj nowe katalogi bazowe)
                    key = watchService.poll(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    if (!running.get()) {
                        break;
                    }
                    continue;
                }

                if (key == null) {
                    registerAvailableRoots();
                    continue;
                }

                Path dir = registeredDirs.get(key);
                if (dir == null) {
                    key.reset();
                    continue;
                }

                boolean shouldSync = false;
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();

                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        shouldSync = true;
                        continue;
                    }

                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> pathEvent = (WatchEvent<Path>) event;
                    Path child = dir.resolve(pathEvent.context());

                    // Jeśli powstał nowy podkatalog, zarejestruj go rekurencyjnie
                    if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                        registerRecursively(child);
                        shouldSync = true;
                        continue;
                    }

                    String fileName = child.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (fileName.endsWith(".json")) {
                        LOGGER.debug("[{}] Wykryto {} w pliku: {}", MOD_ID, kind.name(), child);
                        shouldSync = true;
                    }
                }

                if (!key.reset()) {
                    registeredDirs.remove(key);
                }

                if (shouldSync) {
                    scheduleFullSync("zmiana pliku JSON");
                }
            }
        } catch (ClosedWatchServiceException ignored) {
            // Normalne zamknięcie przy wyłączaniu klienta
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            LOGGER.error("[{}] Krytyczny błąd WatchService: {}", MOD_ID, e.getMessage(), e);
        }
    }

    private void registerAvailableRoots() {
        for (Path root : watchedRoots) {
            if (Files.isDirectory(root)) {
                registerRecursively(root);
            }
        }
    }

    private void registerRecursively(Path start) {
        try {
            Files.walkFileTree(start, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (registeredDirs.containsValue(dir)) {
                        return FileVisitResult.CONTINUE;
                    }
                    try {
                        WatchKey key = dir.register(
                                watchService,
                                StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_MODIFY,
                                StandardWatchEventKinds.ENTRY_DELETE
                        );
                        registeredDirs.put(key, dir);
                        LOGGER.info("[{}] Nasłuchuję katalogu: {}", MOD_ID, dir);
                    } catch (IOException e) {
                        LOGGER.warn("[{}] Nie udało się zarejestrować katalogu {}: {}", MOD_ID, dir, e.getMessage());
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            LOGGER.warn("[{}] Błąd podczas skanowania katalogu {}: {}", MOD_ID, start, e.getMessage());
        }
    }

    /**
     * Planuje opóźnioną (debounced) synchronizację, aby uniknąć wielokrotnego przeładowania
     * podczas jednego zapisu pliku przez mod wWaypoints.
     */
    private synchronized void scheduleFullSync(String reason) {
        if (!running.get() || debounceExecutor == null || debounceExecutor.isShutdown()) {
            return;
        }
        if (pendingSyncTask != null && !pendingSyncTask.isDone()) {
            pendingSyncTask.cancel(false);
        }
        pendingSyncTask = debounceExecutor.schedule(() -> readAndDispatch(reason), DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
    }

    /**
     * Odczytuje pliki JSON w wątku tła i przekazuje sparsowaną listę waypointów do głównego wątku gry.
     */
    private void readAndDispatch(String reason) {
        try {
            List<ParsedWaypoint> parsed = collectWaypointsFromDisk();

            // Bezpieczne przekazanie modyfikacji obiektów Xaero do głównego wątku renderowania/klienta
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null) {
                return;
            }
            client.execute(() -> syncWithXaero(parsed, reason));
        } catch (Exception e) {
            LOGGER.error("[{}] Błąd podczas przygotowywania synchronizacji ({}): {}", MOD_ID, reason, e.getMessage(), e);
        }
    }

    /**
     * Przeszukuje obserwowane katalogi i parsuje wszystkie pliki .json.
     */
    private List<ParsedWaypoint> collectWaypointsFromDisk() {
        List<ParsedWaypoint> results = new ArrayList<>();
        List<Path> jsonFiles = new ArrayList<>();

        for (Path root : watchedRoots) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (name.endsWith(".json") && !name.endsWith(".tmp.json") && !name.startsWith("config")) {
                            jsonFiles.add(file);
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                LOGGER.warn("[{}] Nie udało się przeszukać {}: {}", MOD_ID, root, e.getMessage());
            }
        }

        for (Path file : jsonFiles) {
            String content = readFileWithRetry(file);
            if (content == null || content.isBlank()) {
                continue;
            }
            try {
                JsonElement rootElement = JsonParser.parseString(content);
                extractWaypoints(rootElement, "minecraft:overworld", results);
            } catch (Exception e) {
                LOGGER.warn("[{}] Pominięto niepoprawny plik JSON {}: {}", MOD_ID, file, e.getMessage());
            }
        }

        return results;
    }

    private String readFileWithRetry(Path file) {
        for (int attempt = 1; attempt <= MAX_READ_RETRIES; attempt++) {
            try {
                return Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                if (attempt == MAX_READ_RETRIES) {
                    LOGGER.warn("[{}] Nie udało się odczytać pliku {} po {} próbach: {}",
                            MOD_ID, file, MAX_READ_RETRIES, e.getMessage());
                    return null;
                }
                try {
                    Thread.sleep(100L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * Elastyczny parser obsługujący 3 typowe struktury JSON:
     * A) Tablica główna: [ { "name": "Baza", "x": 100, "y": 64, "z": -50, "dimension": "minecraft:overworld" } ]
     * B) Obiekt z tablicą: { "waypoints": [ ... ] }  (klucz konfigurowalny w JSON_ARRAY_KEYS)
     * C) Mapa wymiarów: { "minecraft:overworld": [ ... ], "minecraft:the_nether": [ ... ] }
     *
     * Po sprawdzeniu rzeczywistego pliku zapisu modu wWaypoints dostosuj stałe KEY_* na górze klasy.
     */
    private void extractWaypoints(JsonElement element, String fallbackDimension, List<ParsedWaypoint> out) {
        if (element == null || element.isJsonNull()) {
            return;
        }

        if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            for (JsonElement item : arr) {
                if (item.isJsonObject()) {
                    ParsedWaypoint wp = parseWaypointObject(item.getAsJsonObject(), fallbackDimension);
                    if (wp != null) {
                        out.add(wp);
                    }
                }
            }
            return;
        }

        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();

            if (looksLikeWaypoint(obj)) {
                ParsedWaypoint wp = parseWaypointObject(obj, fallbackDimension);
                if (wp != null) {
                    out.add(wp);
                }
                return;
            }

            boolean matchedKnownKey = false;
            for (String key : JSON_ARRAY_KEYS) {
                if (obj.has(key) && obj.get(key).isJsonArray()) {
                    extractWaypoints(obj.get(key), fallbackDimension, out);
                    matchedKnownKey = true;
                }
            }
            if (matchedKnownKey) {
                return;
            }

            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                String key = entry.getKey();
                JsonElement value = entry.getValue();
                String inferredDim = looksLikeDimensionKey(key) ? normalizeDimension(key) : fallbackDimension;
                extractWaypoints(value, inferredDim, out);
            }
        }
    }

    private boolean looksLikeWaypoint(JsonObject obj) {
        boolean hasDirectCoords = obj.has(KEY_X) && obj.has(KEY_Z);
        boolean hasNestedPos = (obj.has("pos") && obj.get("pos").isJsonObject())
                || (obj.has("coords") && obj.get("coords").isJsonObject())
                || (obj.has("position") && obj.get("position").isJsonObject());
        return hasDirectCoords || hasNestedPos;
    }

    private ParsedWaypoint parseWaypointObject(JsonObject obj, String fallbackDimension) {
        try {
            boolean enabled = !obj.has(KEY_ENABLED) || safeGetBoolean(obj, KEY_ENABLED, true);

            JsonObject coordSource = obj;
            if (!obj.has(KEY_X) || !obj.has(KEY_Z)) {
                for (String nested : new String[]{"pos", "coords", "position"}) {
                    if (obj.has(nested) && obj.get(nested).isJsonObject()) {
                        coordSource = obj.getAsJsonObject(nested);
                        break;
                    }
                }
            }

            if (!coordSource.has(KEY_X) || !coordSource.has(KEY_Z)) {
                return null;
            }

            int x = (int) Math.round(coordSource.get(KEY_X).getAsDouble());
            int y = coordSource.has(KEY_Y) ? (int) Math.round(coordSource.get(KEY_Y).getAsDouble()) : 64;
            int z = (int) Math.round(coordSource.get(KEY_Z).getAsDouble());

            String rawName = safeGetString(obj, KEY_NAME);
            if (rawName == null || rawName.isBlank()) {
                rawName = safeGetString(obj, "label");
            }
            if (rawName == null || rawName.isBlank()) {
                rawName = safeGetString(obj, "title");
            }
            if (rawName == null || rawName.isBlank()) {
                rawName = "Punkt (" + x + ", " + z + ")";
            }

            String rawDim = safeGetString(obj, KEY_DIMENSION);
            if (rawDim == null || rawDim.isBlank()) {
                rawDim = safeGetString(obj, "world");
            }
            String dimension = (rawDim != null && !rawDim.isBlank())
                    ? normalizeDimension(rawDim)
                    : fallbackDimension;

            int colorIndex = parseColorIndex(obj, DEFAULT_XAERO_COLOR);

            return new ParsedWaypoint(rawName.trim(), x, y, z, dimension, colorIndex, enabled);
        } catch (Exception e) {
            LOGGER.debug("[{}] Nie udało się sparsować pojedynczego waypointu {}: {}", MOD_ID, obj, e.getMessage());
            return null;
        }
    }

    /**
     * Synchronizuje sparsowaną listę waypointów z aktywną sesją Xaero's Minimap.
     * Ponieważ Xaero's World Map współdzieli ten sam plik i model danych (WaypointWorld / WaypointSet),
     * wywołanie saveWaypoints() odświeża punkty jednocześnie na minimapie oraz na pełnoekranowej mapie świata.
     *
     * TA METODA MUSI BYĆ WYWOŁYWANA WYŁĄCZNIE NA GŁÓWNYM WĄTKU KLIENTA!
     */
    private void syncWithXaero(List<ParsedWaypoint> incomingWaypoints, String reason) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.world == null) {
            LOGGER.debug("[{}] Pominięto synchronizację ({}) — gracz nie jest w świecie.", MOD_ID, reason);
            return;
        }

        try {
            // DO WERYFIKACJI W IDE: W nowszych buildach Xaero sesja bywa też dostępna przez
            // BuiltInHudModules.MINIMAP.getCurrentSession() — zweryfikuj po imporcie JAR-a 25.3.2.
            XaeroMinimapSession session = XaeroMinimapSession.getCurrentSession();
            if (session == null) {
                LOGGER.debug("[{}] Brak aktywnej sesji XaeroMinimapSession.", MOD_ID);
                return;
            }

            WaypointsManager waypointsManager = session.getWaypointsManager();
            if (waypointsManager == null) {
                LOGGER.debug("[{}] Brak instancji WaypointsManager.", MOD_ID);
                return;
            }

            WaypointWorld currentWorld = waypointsManager.getCurrentWorld();
            if (currentWorld == null) {
                LOGGER.debug("[{}] Brak aktywnego WaypointWorld w Xaero.", MOD_ID);
                return;
            }

            WaypointSet currentSet = currentWorld.getCurrentSet();
            if (currentSet == null) {
                LOGGER.warn("[{}] Aktywny WaypointWorld nie posiada wybranego WaypointSet.", MOD_ID);
                return;
            }

            String activeDim = normalizeDimension(client.world.getRegistryKey().getValue().toString());
            List<Waypoint> xaeroList = currentSet.getList();

            // 1. Usuń WYŁĄCZNIE poprzednie waypointy zsynchronizowane przez ten mod (prefiks "[wWP] ")
            int removedCount = 0;
            var iterator = xaeroList.iterator();
            while (iterator.hasNext()) {
                Waypoint existing = iterator.next();
                if (existing != null && existing.getName() != null && existing.getName().startsWith(WAYPOINT_PREFIX)) {
                    iterator.remove();
                    removedCount++;
                }
            }

            // 2. Dodaj aktualne waypointy z wWaypoints należące do bieżącego wymiaru
            int addedCount = 0;
            for (ParsedWaypoint wp : incomingWaypoints) {
                if (!wp.dimension().equals(activeDim)) {
                    continue;
                }

                String displayName = wp.name().startsWith(WAYPOINT_PREFIX)
                        ? wp.name()
                        : WAYPOINT_PREFIX + wp.name();
                String initials = buildInitials(wp.name());

                // DO WERYFIKACJI W IDE: sygnatura konstruktora Waypoint(x, y, z, name, initials, color)
                Waypoint xaeroWaypoint = new Waypoint(
                        wp.x(),
                        wp.y(),
                        wp.z(),
                        displayName,
                        initials,
                        wp.colorIndex()
                );
                xaeroWaypoint.setDisabled(!wp.enabled());
                xaeroList.add(xaeroWaypoint);
                addedCount++;
            }

            // 3. Wymuś zapis na dysku metodą Xaero, aby natychmiast odświeżyć Minimapę i World Map
            // DO WERYFIKACJI W IDE: nazwa metody zapisu w Xaero 25.3.2_Fabric_1.21.11
            waypointsManager.saveWaypoints(currentWorld);

            LOGGER.info("[{}] Zsynchronizowano ({}) dla {}: usunięto {}, dodano {}.",
                    MOD_ID, reason, activeDim, removedCount, addedCount);
        } catch (NoClassDefFoundError | NoSuchMethodError e) {
            LOGGER.error("[{}] Niezgodność wersji API Xaero's Minimap! Zweryfikuj sygnatury metod dla {}: {}",
                    MOD_ID, "25.3.2_Fabric_1.21.11", e.getMessage());
        } catch (Exception e) {
            LOGGER.error("[{}] Nieoczekiwany błąd podczas synchronizacji z Xaero: {}", MOD_ID, e.getMessage(), e);
        }
    }

    private static String buildInitials(String rawName) {
        String clean = rawName.trim();
        if (clean.isEmpty()) {
            return "W";
        }
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase(Locale.ROOT);
    }

    private static boolean looksLikeDimensionKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("overworld")
                || lower.contains("nether")
                || lower.contains("the_end")
                || lower.contains(":");
    }

    private static String normalizeDimension(String dim) {
        String lower = dim.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("overworld") || lower.equals("dim0") || lower.equals("world")) {
            return "minecraft:overworld";
        }
        if (lower.equals("nether") || lower.equals("the_nether") || lower.equals("dim-1")) {
            return "minecraft:the_nether";
        }
        if (lower.equals("end") || lower.equals("the_end") || lower.equals("dim1")) {
            return "minecraft:the_end";
        }
        if (!lower.contains(":")) {
            return "minecraft:" + lower;
        }
        return lower;
    }

    private static int parseColorIndex(JsonObject obj, int fallback) {
        if (!obj.has(KEY_COLOR) || obj.get(KEY_COLOR).isJsonNull()) {
            return fallback;
        }
        JsonElement el = obj.get(KEY_COLOR);
        try {
            if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
                int idx = el.getAsInt();
                return (idx >= 0 && idx <= 15) ? idx : fallback;
            }
        } catch (Exception ignored) {
            // Jeśli kolor jest zapisany jako hex, używamy domyślnego indeksu Xaero
        }
        return fallback;
    }

    private static String safeGetString(JsonObject obj, String key) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            return obj.get(key).getAsString();
        }
        return null;
    }

    private static boolean safeGetBoolean(JsonObject obj, String key, boolean fallback) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            try {
                return obj.get(key).getAsBoolean();
            } catch (Exception ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /** Niezmienny rekord reprezentujący pojedynczy waypoint odczytany z pliku wWaypoints. */
    private record ParsedWaypoint(
            String name,
            int x,
            int y,
            int z,
            String dimension,
            int colorIndex,
            boolean enabled
    ) {}
}
