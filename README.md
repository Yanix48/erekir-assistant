# Erekir Assistant (v1.0.0)

**Choose language / Выберите язык:** [**English**](#english) | [**Русский**](#русский) | [README\_EN.md](README_EN.md) | [README\_RU.md](README_RU.md)

\---

## English

A planning, logistics, defense, and construction assistant mod for **Mindustry v8 (build 160.8)**, built **exclusively for Erekir** (Java 17).

* **Automatic language detection**: uses Mindustry's built-in locale (`bundles/bundle.properties` for English, `bundles/bundle\\\\\\\_ru.properties` for Russian) with no extra language switch inside the bot UI.
* **Ghost helper unit (`GhostUnitEntity`)**: invisible to enemy turrets and immune to damage/splash.
* **Player Build Assist (ON/OFF)**: highest-priority assist for any block slower to build than a beryllium wall.
* **Drill presets \& per-drill toggles**: `Basic (eco)`, `Auto (all)`, `Top (large)` across all 6 Erekir drills.
* **Safe disk persistence**: stores enemy base snapshots atomically in `Vars.dataDirectory/erekir-assistant/captured-bases/` instead of `settings.bin`.

Build \& install:

```powershell
gradle clean test jar
```

Copy `build/libs/ErekirAssistant-1.0.0.jar` to your Mindustry v8 (build 160.8) `mods/` folder.

\---

## Русский

Мод-помощник для **Mindustry v8 (build 160.8)**, созданный **исключительно для планеты Эрекир** (Java 17).

* **Автоматический выбор языка**: подхватывается из настроек самой Mindustry (`bundles/bundle.properties` — английский, `bundles/bundle\\\\\\\_ru.properties` — русский), без лишнего переключателя внутри меню бота.
* **Невидимый бот (`GhostUnitEntity`)**: турели врага не видят бота и не наносят ему урон.
* **Помощь в стройке (ВКЛ/ВЫКЛ)**: наивысший приоритет для любых блоков, строящихся дольше бериллиевой стены.
* **Выбор буров и пресеты**: `Базовые (эконом)`, `Авто (все)`, `Топ (крупные)` и отдельные переключатели для всех 6 буров Эрекира.
* **Безопасное сохранение снимков баз**: атомарная запись в `Vars.dataDirectory/erekir-assistant/captured-bases/` вместо `settings.bin`.

Сборка и установка:

```powershell
gradle clean test jar
```

Скопируйте `build/libs/ErekirAssistant-1.0.0.jar` в папку `mods/` игры Mindustry v8 (build 160.8).

## Platform support

* **Desktop (Windows / Linux / macOS)**, Mindustry v8 (build **160.x**). Android DEX packaging is not included in this release.

## Поддерживаемые платформы

* **ПК (Windows / Linux / macOS)**, Mindustry v8 (билд **160.x**). Сборка DEX для Android в этот релиз не включена.

## от автора

* что хочу сказать от себя, мод сырой и создавался с целью облегчить себе прохождение и заменить отсутствие друзей которые бы разбирались и действительно играли в mindustry его полезность для опытного игрока заканчивается с появлением т2 заводов, код который я пишу через gemini полноценно проработать все аспекты на данный момент разработки не смог, бот может сломать вам все ваше производство подключив что либо не так, как вы себе представляете, командование юнитами доверять ему так же не советую, можно экспериментировать с этим, но назвать его удачным стратегом я не могу, полностью заменить игрока он не может и использование его в своем прохождении компании эрекира это ваша ответственность, я активно тестировал большинство механик лично, обновлял логику боту настолько насколько это было возможно и в целом он получился неплохим компаньоном который может как самый настоящий друг помочь добыть 200  берилия для ваших построек.
* A personal note from me: this mod is still rough around the edges. I originally made it to make my own playthrough easier and to fill in for not having friends who really know and play Mindustry. For an experienced player, its usefulness pretty much runs out once T2 factories show up. The code I'm writing with Gemini hasn't been able to properly nail down every single aspect at this stage of development — the bot can break your entire production line by connecting something differently than you'd expect. I also wouldn't trust it with commanding your units: it's fun to experiment with, but I wouldn't call it a good strategist. It can't fully replace a real player, so using it in your Erekir campaign is at your own risk. That said, I've actively tested most mechanics myself and updated the bot's logic as much as I could, and overall it turned out to be a pretty solid companion — one that can help you mine 200 beryllium for your builds, just like a real friend.
* Found a bug or have feedback? Open an issue on GitHub!
* Нашли баг или хотите оставить отзыв? откройте issue на GitHub!

