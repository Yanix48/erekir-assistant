# Erekir Assistant (v1.0.0)

**Choose language / Выберите язык:** **[English](#english)** | **[Русский](#русский)** | [README_EN.md](README_EN.md) | [README_RU.md](README_RU.md)

---

## English

A planning, logistics, defense, and construction assistant mod for **Mindustry v8 (build 160.8)**, built **exclusively for Erekir** (Java 17).

- **Automatic language detection**: uses Mindustry's built-in locale (`bundles/bundle.properties` for English, `bundles/bundle_ru.properties` for Russian) with no extra language switch inside the bot UI.
- **Ghost helper unit (`GhostUnitEntity`)**: invisible to enemy turrets and immune to damage/splash.
- **Player Build Assist (ON/OFF)**: highest-priority assist for any block slower to build than a beryllium wall.
- **Drill presets & per-drill toggles**: `Basic (eco)`, `Auto (all)`, `Top (large)` across all 6 Erekir drills.
- **Safe disk persistence**: stores enemy base snapshots atomically in `Vars.dataDirectory/erekir-assistant/captured-bases/` instead of `settings.bin`.

Build & install:
```powershell
gradle clean test jar
```
Copy `build/libs/ErekirAssistant-1.0.0.jar` to your Mindustry v8 (build 160.8) `mods/` folder.

---

## Русский

Мод-помощник для **Mindustry v8 (build 160.8)**, созданный **исключительно для планеты Эрекир** (Java 17).

- **Автоматический выбор языка**: подхватывается из настроек самой Mindustry (`bundles/bundle.properties` — английский, `bundles/bundle_ru.properties` — русский), без лишнего переключателя внутри меню бота.
- **Невидимый бот (`GhostUnitEntity`)**: турели врага не видят бота и не наносят ему урон.
- **Помощь в стройке (ВКЛ/ВЫКЛ)**: наивысший приоритет для любых блоков, строящихся дольше бериллиевой стены.
- **Выбор буров и пресеты**: `Базовые (эконом)`, `Авто (все)`, `Топ (крупные)` и отдельные переключатели для всех 6 буров Эрекира.
- **Безопасное сохранение снимков баз**: атомарная запись в `Vars.dataDirectory/erekir-assistant/captured-bases/` вместо `settings.bin`.

Сборка и установка:
```powershell
gradle clean test jar
```
Скопируйте `build/libs/ErekirAssistant-1.0.0.jar` в папку `mods/` игры Mindustry v8 (build 160.8).

## Platform support

- **Desktop (Windows / Linux / macOS)**, Mindustry v8 (build **160.x**). Android DEX packaging is not included in this release.

## Поддерживаемые платформы

- **ПК (Windows / Linux / macOS)**, Mindustry v8 (билд **160.x**). Сборка DEX для Android в этот релиз не включена.
