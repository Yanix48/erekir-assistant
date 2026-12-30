# Erekir Assistant (v1.0.0)

**Language:** **English** | [Русский](README_RU.md)

A planning, logistics, defense, and construction assistant mod for **Mindustry v8 (build 160.8)**, built **exclusively for Erekir** (Java 17).

## Highlights
- **Automatic Language Support**: follows your Mindustry language setting via `bundles/bundle.properties` (English, default) and `bundles/bundle_ru.properties` (Russian) — no extra language toggle inside the bot UI.
- **Ghost Helper Unit (`GhostUnitEntity`)**: invisible to enemy turrets (`targetable`, `hittable`, `checkTarget`, `killable` all return `false`) and immune to damage/splash. Legacy bot units from older saves are replaced automatically.
- **Player Build Assist (ON/OFF)**: highest-priority mode that pauses other bot tasks to help finish any player-built block slower than a beryllium wall.
- **Drill Selection & Presets**: `Basic (eco)`, `Auto (all)`, `Top (large)`, plus per-drill toggles for all 6 Erekir drills, honored across mining, `createForDemand`, and `createUpgradePlan`.
- **Safe Disk Persistence**: enemy base capture snapshots are stored atomically as UTF-8 files under `Vars.dataDirectory/erekir-assistant/captured-bases/` instead of `settings.bin` (prevents `UTFDataFormatException`).

## Build & Install (Windows / JDK 17)
```powershell
gradle clean test jar
```
Copy `build/libs/ErekirAssistant-1.0.0.jar` into your Mindustry v8 (build 160.8) `mods/` folder.

## Platform support

- **Desktop (Windows / Linux / macOS)**, Mindustry v8 (build **160.x**). Android DEX packaging is not included in this release.
