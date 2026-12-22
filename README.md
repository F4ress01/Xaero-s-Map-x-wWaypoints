# Xaero's Map x wWaypoints

Kliencki mod (bridge) dla **Minecraft 1.21.11** na **Fabric Loader**, który w czasie rzeczywistym synchronizuje waypointy z modu **wWaypoints (by wSmoothie)** na **Xaero's Minimap** oraz **Xaero's World Map**.

## Jak to działa

- Działa wyłącznie po stronie klienta (`"environment": "client"`).
- Nie dekompiluje ani nie modyfikuje pliku `.jar` modu **wWaypoints** (licencja *All Rights Reserved*) — obserwuje pliki zapisu JSON na dysku (`config/wwaypoints/` oraz `wwaypoints/`) w wątku daemon (`WatchService`).
- Bezpiecznie przekazuje aktualizację do głównego wątku gry przez `MinecraftClient.getInstance().execute(...)`.
- Oznacza przeniesione punkty prefiksem `[wWP] `, dzięki czemu ręcznie utworzone waypointy gracza w Xaero pozostają nietknięte.
- Wymusza `saveWaypoints(...)`, aby natychmiast odświeżyć punkty na minimapie oraz na pełnoekranowej World Map.

## Struktura moda

```text
.
├── .github/workflows/build.yml
├── build.gradle
├── gradle.properties
├── settings.gradle
├── LICENSE
├── README.md
└── src/
    └── main/
        ├── java/
        │   └── pl/xaerosmapxwwaypoints/
        │       └── XaerosMapXWWaypointsClient.java
        └── resources/
            └── fabric.mod.json
```

## Wymagania

- **JDK 21**
- **Minecraft** `1.21.11`
- **Fabric Loader** `>= 0.18.4`
- **Fabric API** `0.141.1+1.21.11`
- **Xaero's Minimap** (`25.3.2_Fabric_1.21.11`, Modrinth Maven: `maven.modrinth:1bokaNcj:62EynHPJ`)
- **wWaypoints** (by wSmoothie)
- *(Opcjonalnie)* **Xaero's World Map**

## Kompilacja

```bash
gradle wrapper --gradle-version 9.2.1
./gradlew build
```

Gotowy plik `.jar` znajdziesz w `build/libs/xaeros-map-x-wwaypoints-1.0.0.jar`.

## Ważne przed pierwszym uruchomieniem

1. Po otwarciu projektu w IDE (np. IntelliJ IDEA) sprawdź 3 miejsca oznaczone komentarzem `DO WERYFIKACJI W IDE` w klasie `XaerosMapXWWaypointsClient.java` (wewnętrzne API Xaero `25.3.2`).
2. Sprawdź rzeczywisty plik zapisu JSON tworzony przez **wWaypoints** i w razie potrzeby dopasuj stałe `JSON_ARRAY_KEYS` oraz `KEY_*` na górze klasy `XaerosMapXWWaypointsClient.java`.
