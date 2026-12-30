## 1.0.0

- Первый публичный релиз (`1.0.0`, трёхкомпонентный semver для корректной работы встроенного обновления Mindustry).
- В `mod.json` и `LICENSE` указан автор `yanix48`.
- Основан на сборке разработки `4.7.6` (поддержка Mindustry v8 `160.8`, перевод EN/RU с переключателем в настройках, иконка `icon.png`, `GhostUnitEntity`, диагностические логи `ModLog`, усиленная безопасность `SchematicCatalog` и `BaseCaptureTracker`, авто-релиз в GitHub Actions по тегу `v*`).

## 4.7.6

- Добавлен файл лицензии `LICENSE` (MIT, `Copyright (c) 2026 Community project`).
- Обновлён `.github/workflows/build.yml`: при отправке тега `v*` (например, `v4.7.6`) автоматически создаётся GitHub Release `Erekir Assistant v4.7.6 [v160]` с прикреплённым `.jar` (не pre-release), что требуется для автоматической индексации в магазине модов Mindustry (`Anuken/MindustryMods`).
- В `README.md`, `README_EN.md` и `README_RU.md` добавлена пометка о поддержке Desktop (Mindustry v8, build `160.x`).

## 4.7.5

- Добавлен модуль диагностического логирования `erekirassistant.util.ModLog` (кольцевой буфер на 500 строк, запись в `<data>/erekir-assistant/logs/erekir-assistant.log` с ротацией по 1 МБ в `.log.1`).
- Автоматическая анонимизация путей (`<data>`, `<home>`, `<user_dir>`) и удаление переводов строк внутри сообщений: логи не содержат имени пользователя ПК, hostname или секретов.
- В стандартные настройки игры (**Settings → Erekir Assistant**) добавлены: переключатель **Логи работы (ВКЛ/ВЫКЛ)**, **Скопировать отчёт логов**, **Сохранить лог в файл** и **Очистить логи**.
- Подключены записи событий в `ErekirAssistant`, `SchematicCatalog` и `BaseCaptureTracker`.
- Добавлен unit-тест `src/test/java/erekirassistant/util/ModLogTest.java`.

## 4.7.4

- Проведён аудит безопасности и приватности: в проекте, конфигах, метаданных PNG и ZIP-архиве отсутствуют данные об авторе, пути локального ПК, логины, email и секреты.
- `SchematicCatalog.java`: добавлена строгая проверка URL (`isAllowedUrl` — только публичные `https://` без `user:pass@`, `localhost`, loopback, RFC1918 и link-local адресов), лимиты размера ответа (1 МБ), числа записей (200), длины полей (`name` 120, `category` 60, `base64` 65 536) и префикса `bXNja`; сообщения об ошибках переведены через `Loc.tr(...)`.
- `BaseCaptureTracker.java`: добавлено ограничение размера при чтении файла снимка (`MAX_SNAPSHOT_BYTES = 16 МБ`).
- Добавлен unit-тест `src/test/java/erekirassistant/schematics/SchematicCatalogSecurityTest.java`.

# Changelog

## 4.7.3 — 2026-12-30

### Перевод (полная англо-локализация всего UI)
- Переведены на **EN / RU** через `Loc.tr(...)` **все 10 диалогов** (`DefenseSetupDialog`, `ArmyCommandDialog`, `ArmyPreviewDialog`, `AssistantDialog`, `BaseCaptureDialog`, `MiningSetupDialog`, `PlanPreviewDialog`, `PowerSetupDialog`, `SchematicsDialog`, `UnitProductionDialog`), а также HUD-кнопки/тосты в `ErekirAssistant.java` (`Assistant`, `Confirm`, `Plan`, `Commander: ON/OFF`).
- Добавлены `displayTitle()` в `DefensePlanFactory.DefensePreset`, `DefensePlanFactory.WallMaterial` и `PowerFarmPlanFactory.PowerFarmMode` для полного перевода всех вариантов рубежей, материалов стен и энергоферм.

## 4.7.2 — 2026-12-30

### Добавлено (переключатель языка в настройках игры)
- **`ErekirAssistant.java` (`registerGameSettings()`)**: добавлена вкладка **«Erekir Assistant»** в стандартные **Настройки Mindustry** (`Vars.ui.settings.addCategory(...)`, вне интерфейса бота) с кнопкой переключения языка **Auto / English / Русский**.
- **`i18n/Loc.java`**: добавлено сохранение выбранного режима языка в `Core.settings` (`erekir-assistant-language`: `auto` | `en` | `ru`) и методы `getLanguageMode()`, `setLanguageMode(...)`, `cycleLanguageMode()`, `getLanguageModeLabel()`.
- **Тесты (`LocTest.java`)**: добавлен тест `manualLanguageModeOverridesAndCyclesCleanly()`.

## 4.7.1 — 2026-12-30

### Добавлено (локализация EN/RU и выбор языка до установки)
- **Выбор языка до скачивания/установки**: обновлены двуязычный `README.md` (с переключателем `[English] | [Русский]` в шапке) и отдельные файлы `README_EN.md` и `README_RU.md`.
- **Автоматическая локализация без переключателя в меню бота**: добавлены `i18n/Loc.java`, `bundles/bundle.properties` (English, default), `bundles/bundle_ru.properties` (Russian) и `from('bundles') { into 'bundles' }` в `build.gradle`. Язык подхватывается автоматически по `Core.bundle.getLocale()` самой Mindustry.
- **Адаптация UI под английский**: переведены `ErekirAssistant.java`, `AssistantDialog.java` и `MiningSetupDialog.java` через `Loc.get(...)` / `Loc.tr(...)`.
- **Тесты**: добавлен `LocTest.java`.

## 4.7.0 — 2026-12-30

### Обновлено (под Mindustry v8 build 160.8)
- **Версия игры `160.4 → 160.8`**: обновлены `build.gradle` (`com.github.Anuken.Mindustry:core:v160.8`), `mod.json` (`minGameVersion: "160.8"`), `README.md`, `PROJECT_HANDOFF.txt`, а также комментарии в `HeatRouter.java` и `PowerHeatValidator.java`.

### Улучшено и исправлено
- **`maintenance/BaseCaptureTracker.java`**: запись снимков вражеских баз стала атомарной (через временный файл `.tmp` с последующим `moveTo`) и ограничена интервалом не чаще 1 раза в 5 секунд (`MIN_SAVE_INTERVAL_MS`).
- **`mining/MiningPlanFactory.java`**: `createUpgradePlan()` и `createForDemand(...)` теперь строго учитывают `isDrillEnabled(...)` (выбранный игроком пресет/набор буров).
- **`ui/MiningSetupDialog.java`**: на кнопке «Все доступные ресурсы» отображается текущий пресет буров (`Авто`, `Базовые`, `Топ`, `Свой набор`).
- **`ui/AssistantDialog.java`**: кнопка режима «Помощь в стройке (> бериллиевой стены)» показывает живой статус `ПОМОГАЮ`, когда бот прямо сейчас достраивает блок за игроком.
- **Тесты**: добавлены `MiningPlanFactoryDrillSelectionTest`, `AssistantBotAssistModeTest`, а также расширены `BaseCaptureTrackerTest` и `DuctThroughputPlannerTest`.

## 4.6.0 — 2026-12-29

### Исправлено (бот невидим для турелей и врагов)
- **`bot/AssistantBot.java`**: введён собственный подкласс `GhostUnitEntity extends UnitEntity` вместо обычного `UnitEntity::create`. Переопределены `targetable(Team) -> false`, `hittable() -> false`, `checkTarget(boolean, boolean) -> false` (прямо используется сканированием целей у турелей), `killable() -> false`, а также `damage(...)` и `kill()`.
- **Авто-замена со старых сохранений**: в `spawnForLocalPlayer(...)` старый `UnitEntity` автоматически удаляется и заменяется на `GhostUnitEntity` на тех же координатах, чтобы турели не видели бота даже в существующих секторах.

## 4.5.31 — 2026-12-29

### Добавлено (иконка мода)
- **`icon.png` (256×256)** и **`build.gradle`**: создана пиксельная иконка мода в стиле Mindustry/Erekir на основе оригинального спрайта бота `sprites/erekir-assistant.png` (чёткий апскейл 3× nearest-neighbor на тёмно-сланцевом фоне с акцентом `#ffd37f`). Файл добавлен в корень JAR в задаче `jar { from('icon.png') }`, чтобы Mindustry автоматически отображала её в списке модов.

## 4.5.30 — 2026-12-29

### Исправлено (ошибка компиляции 4.5.29)
- **`bot/AssistantBot.java:278`**: удалён несуществующий вызов `ai.setTarget(...)`; ветка помощи игроку (`hasAssist`) теперь передаёт `tx, ty, stopRadius, lookX, lookY` в общий блок движения `AssistantBot.update()`, как и остальные режимы.

## 4.5.29 — 2026-12-29

### Добавлено (режим помощи в достройке)
- **Приоритетный режим «Помощь в стройке» (`bot/AssistantBot.java`, `planning/PlanExecutor.java`, `ui/AssistantDialog.java`)**:
  - Добавлен переключатель **ВКЛ/ВЫКЛ** в меню «Автоматизация и ИИ» (`Помощь в стройке (> бериллиевой стены)`), сохраняемый в `Core.settings` (по умолчанию ВЫКЛ).
  - Когда режим включён и игрок строит (или поставил в очередь) блок, время постройки которого строго больше `Blocks.berylliumWall.buildTime`, бот ставит эту задачу **выше всего остального** (превыше планов строительства, сопровождения армии и режима «Свобода»), подлетает и помогает достраивать блок.
  - `PlanExecutor.update()` автоматически приостанавливается на время `bot.isAssistingPlayer()` без потери прогресса и продолжает план сразу после завершения помощи.

## 4.5.28 — 2026-12-26

### Исправлено (критическая поломка `settings.bin` — `UTFDataFormatException`)
- **`maintenance/BaseCaptureTracker.java`**: данные снимков вражеских баз больше **не записываются** в `Core.settings` (`settings.bin`), где Java `writeUTF` ограничивает одну строку размером 65 535 байт. Вместо этого каждый сектор/карта сохраняется в отдельный UTF-8 файл в `Vars.dataDirectory/erekir-assistant/captured-bases/<safeFileName>.txt` без ограничения размера.
- **Авто-очистка старых ключей (`BaseCaptureTracker.purgeLegacySettingsKeys()` + `ErekirAssistant.java`)**: при загрузке мода (`ClientLoadEvent`) все устаревшие ключи `erekir-assistant.captured-bases.*` мигрируются в отдельные файлы (если их ещё нет), удаляются из `Core.settings` и выполняется `Core.settings.forceSave()`.
- **Тесты (`BaseCaptureTrackerTest.java`)**: добавлен тест `safeFileNameStripsInvalidWindowsCharsAndPrefix()`.

## 4.5.27 — 2026-12-24

### Добавлено и исправлено (выбор буров и экономия на ранних стадиях)
- **Выбор буров (`mining/MiningPlanFactory.java`, `ui/MiningSetupDialog.java`)**: в «Настройке развития ресурсов» добавлены пресеты **Базовые (эконом)** / **Авто (все)** / **Топ (крупные)** и индивидуальные переключатели для всех 6 буров Эрекира (`Plasma Bore`, `Large Plasma Bore`, `Cliff Crusher`, `Large Cliff Crusher`, `Impact Drill`, `Eruption Drill`). Выбор сохраняется в `Core.settings` и фильтрует `buildAvailableSpecs()`.
- **Исправлен ранний апгрейд до дорогих буров (`mining/MiningPlanFactory.java`)**:
  - В `orderSpecsForDeposit(...)` порог богатства жилы возвращён на `dep.freeCount(terrain)` (физические тайлы руды, а не удвоенные грани тонкой стены); подняты требования по ресурсам в ядре (`beryllium >= 180`, `silicon >= 120` для 3×3 и `300/200/150` для `eruptionDrill`).
  - Добавлена явная сортировка для `impactDrill` vs `eruptionDrill` (раньше оба имели равный приоритет `1`).
  - В цикле подбора буров бот больше не перезаписывает уже подходящий приоритетный (например, базовый) бур более дорогим только ради большего `totalRate()`.

## 4.5.26 — 2026-12-24

### Исправлено (ошибки компиляции из `gradle clean test jar` на 4.5.25)
- **`maintenance/BaseCapturePlanFactory.java:466`**: в `countRemainingByStage(...)` при `team == null` исправлен ошибочный возврат `AssistantPlan` (с несуществующей переменной `planTitle`) на `return counts;`.
- **`mining/DrillSelector.java:261` и `mining/OreScanner.java:185`**: заменены несуществующие вызовы `Vars.world.inBounds(tx, ty)` на `Vars.world.tile(tx, ty) != null` (в Mindustry v8 `World.tile(x, y)` возвращает `null` за границами карты).

## 4.5.25 — 2026-12-22

### Исправлено (по аудиту 4.5.24)
- **Направленная связность (`logistics/DuctThroughputPlanner.java`)**: удалена неориентированная `areDuctsConnected()`; `analyzeLiveDuctNetwork()` переведена на два строго направленных прохода — `upstream` (только входящие связи `nb -> cur` и входящие `ductBridge` для подсчёта производителей) и `downstream` (только исходящие связи `cur -> nb` и исходящие `ductBridge` для подсчёта потребителей). Выделен чистый предикат `canPushDirection(...)` для headless-тестов.
- **Подсчёт граней (`mining/MiningPlanFactory.java`)**: новый метод `OreDeposit.freeMiningFaces(Terrain)` подключён к ранжированию месторождений и `orderSpecsForDeposit(...)` (выбор 3×3 буров по фактическим доступным граням `WALL`/`CRUSH`).
- **Диагностика жидкостей (`mining/MiningPlanFactory.java`)**: в `wireInputToFactory()` причины отказов обязательной жидкости (вода/водород) из `localWarn` больше не теряются при откате — они сохраняются в `candidateWarnings` и добавляются в итоговый список предупреждений без дублей.
- **Тесты**: добавлены новые `@Test` проверки в `DuctThroughputPlannerTest` (параллельные, встречные, прямые линии, Т-образные соединения и распределители) и `OreDepositTest` (`freeCount` vs `freeMiningFaces` по мере захвата граней).

## 4.5.24 — 2026-12-22

### Исправлено (по аудиту 4.5.23)
- **P0.1 (`logistics/DuctThroughputPlanner.java`)**: в `analyzeLiveDuctNetwork()` добавлена проверка направления соединений (`areDuctsConnected` / `canPushDuctItem`), чтобы параллельные соседние конвейеры не объединялись в одну сеть; добавлен флаг `truncated` в `DuctNetworkStats` (при превышении лимита `maxVisited = 400` свободный профицит возвращается как `0`, а нагрузка как `Float.MAX_VALUE`, и донор пропускается в подборе линий); покрытие живых буров теперь считается по фактическим тайлам руды/стены (`estimateLiveDrillCoverage`), а не по `b.size`.
- **P0.2 (`mining/MiningPlanFactory.java`)**: `routeDrillLiquids(...)` переведена на возврат `boolean` (возвращает `false`, если обязательная жидкость — вода для `impactDrill` или водород для `largePlasmaBore` / `eruptionDrill` / `largeCliffCrusher` — не подключена; необязательный азотный буст не ломает результат). Оба места вызова проверяют результат и откатывают бур/подключение при отказе обязательной жидкости.
- **P0.3 (`units/UnitProductionPlanFactory.java`)**: отсутствующий рецепт юнита в сборочном цехе (`matched == null`) теперь возвращает `false` с предупреждением вместо ложного `true`; неизвестный требуемый юнит-ингредиент (`reqOpt == null`) помечает `allOk = false` и добавляет предупреждение вместо тихого `continue`.
- **P1 (`units/UnitProductionPlanFactory.java`)**: в `wireStageItemInputs()` добавлен транзакционный откат (`preTapOcc`, `preTapDuct`, `preTapLiq`) перед `ductPlanner.tapExistingItemLine(...)` с восстановлением состояния при пустом маршруте или недостижимом порте.
- **P1 (`mining/OreDeposit.java`)**: добавлен метод `freeMiningFaces(Terrain)` для подсчёта всех доступных граней добычи у `WALL`/`CRUSH` месторождений отдельно от `freeCount(Terrain)` (число тайлов с хотя бы одной свободной гранью).
- **P2 (`PROJECT_HANDOFF.txt`)**: актуализирована версия с устаревшей `4.5.12` до `4.5.24`.

## 4.5.23 — 2026-12-22
- **Чистка оставшихся некритичных замечаний аудита**:
  - `DuctThroughputPlanner`: при слиянии с живой линией в `occupied` записываются только фактические шаги маршрута (`mergeLive`/`trunk`), а не временная заглушка `mergeOcc`; проверка `liveSurplus` в `tapExistingItemLine` перенесена строго до мутации `occupied` и `plannedItemByTile`; добавлены null-проверки `occupied != null`.
  - `IndustryClusterPlanner`: на выходной конвейер кластера передаётся `ductPlanner.plannedItemMap()`.
  - `BaseCapturePlanFactory`: в legacy-методах `collectCandidates` и `collectDerelictBuildings` добавлен запрет `Blocks.beamTower` и проверка `bannedBlocks` через `isBuildable(...)`.

## 4.5.22 — 2026-12-22
- **Исправлена ошибка компиляции (P0) в `ErekirAssistant.selectionLabel` и оставшиеся P1**:
  - `ErekirAssistant.java`: убран модификатор `static` у `selectionLabel(SelectionMode)`, обращающегося к нестатическому полю `captureCornerSet`.
  - `PlanDiagnostics`, `PlanRecoveryManager`, `PlanPreviewDialog`: сохранены флаги `allowPartialInfrastructure` и `allowPartialCost` при удалении шагов, восстановлении плана и автоисправлении сетей (9-аргументный конструктор `AssistantPlan`).
  - `BaseCapturePlanFactory`: добавлены проверки `team == null` в `createForArea(...)` и `create(...)`.
  - `ConnectPlanFactory`: добавлена проверка `team.data() == null || team.data().buildings == null`.
  - `InfrastructureGraph`: в `connectRouterItem` исключён входящий `ITEM_BRIDGE`.

## 4.5.21 — 2026-12-22
- **Исправлена ошибка компиляции (P0) и основные баги полного аудита 4.5.20**:
  - `ErekirAssistant`: исправлен вызов `statusBar.button(...)` для кнопки паузы — заменён на валидную перегрузку Arc `button(btn -> btn.label(() -> ...), Styles.defaultt, () -> ...)`, добавлена проверка `act != null`.
  - `AssistantPlan` / `PlanDiagnostics`: добавлен геттер `allowPartialInfrastructure()`; диагностика теперь учитывает `allowPartialInfrastructure` и `allowPartialCost`.
  - `PlanExecutor`: `resume()` очищает `unit.clearBuilding()` от посторонних планов; `skipCurrentStep()` игнорируется на паузе.
  - `PlanPreviewRenderer` / `AssistantDialog`: кольцо бота подсвечивается золотым (`Color.gold`) на паузе; в главном меню показывается статус `[gold]На паузе:[white]` и кнопка `Icon.play`/`Icon.pause`.
  - `LiquidThroughputPlanner`: добавлены проверки `occupied != null` перед `addAll`/`contains`; при переиспользовании `plannedElectrolyzers` в `occupied` записываются все тайлы маршрута `withPort`.
  - `PowerAuditor` / `HeatRouter`: убраны последние ссылки на `Blocks.beamTower` в `hasPlannedPowerLinkNear`/`hasPlannedPowerNear`; добавлены null-проверки `team.data()`/`buildings`/`steps`.
  - `PowerHeatValidator`: исправлен перепутанный порядок аргументов `new InfraIssue(..., n.stepIndex, n.x, n.y, ...)`.
  - `SafeBuild`: добавлена проверка `b.block != null` перед `b.block.alwaysReplace`.
  - `DefensePlanFactory`: добавлены проверки `team == null` в `create(...)` и `createAt(...)`.
  - `BaseCaptureTracker`: исключены лишние аллокации `new CapturedBase(...)` на каждом 30-м тике для неизменных вражеских ядер.

## 4.5.20 — 2026-12-22
- **Пауза и продолжение строительства (`PlanExecutor`, `ErekirAssistant`)**:
  - В `PlanExecutor` добавлено состояние `paused` и методы `pause()`, `resume()`, `togglePause()`, `isPaused()`.
  - На паузе `PlanExecutor.update()` останавливает прогресс плана и очищает очередь строительства у юнита (`unit.clearBuilding()`), а `currentTargetTile()` возвращает `null` — благодаря этому `AssistantBot` автоматически освобождается и переключается на другие задачи (ремонт, добычу руды в режиме «Свобода», сопровождение армии или следование за игроком), не теряя прогресс плана.
  - При нажатии «Продолжить» строительство возобновляется ровно с того же шага с сбросом таймеров зависания.
  - В HUD-панели справа добавлена кнопка **«Пауза стройки» / «Продолжить»** и статус `[gold]Пауза: X/Y[white]`; кнопка «Пропустить блок» скрывается на время паузы.

## 4.5.19 — 2026-12-22
- **Исправления по полному 3-трековому аудиту кода (4.5.12–4.5.18)**:
  - **Восстановление базы и UI (`AssistantPlan`, `BaseCapturePlanFactory`, `BaseCaptureTracker`, `ErekirAssistant`)**:
    - В `AssistantPlan` добавлен флаг `allowPartialCost`: план восстановления области (`createForArea`) теперь действительно остаётся исполняемым (`canExecute() == true`) при частичной нехватке ресурсов.
    - В `BaseCapturePlanFactory.createForArea(...)` убраны жёсткие каскадные зависимости всех построек от единственного `coreStepIndex`/`firstPowerIdx` (одна заблокированная клетка больше не отменяет весь план); при пропуске уже восстановленных союзных зданий теперь сверяются anchor-координаты, `rotation` и `config`.
    - В `BaseCaptureTracker` обновление снимка теперь отслеживает изменение `config()` (до аллокации `BuildingSnapshot`), при разрушении ядра заполняет срез построек в `CapturedBase` для legacy-совместимости, включает имя файла карты в `resolveCurrentMapKey()` для пользовательских карт и использует `split("/", -1)` для `PA:` (сохраняет хвостовой `null`).
    - В `ErekirAssistant` вынесен `clearSelection()`, сбрасывающий `captureCornerSet` при загрузке мира и нажатии «Отменить выбор».
  - **Питание, электролизёры и конвейеры (`PowerRouter`, `LiquidThroughputPlanner`, `DuctThroughputPlanner`)**:
    - В `PowerRouter` удалена мёртвая константа `BEAM_TOWER_RANGE`, упрощён `srcHalf`, а в `collectEnergizedPlannedTiles` исключены существующие `Blocks.beamTower` (строгий запрет опоры на лучевые башни).
    - В `LiquidThroughputPlanner` переиспользование `plannedElectrolyzers` выбирает ближайший электролизёр в пределах `MAX_EXISTING_HYDROGEN_DIST`, выходная труба стартует строго от клетки выхода по `portDir` (порт всегда смотрит в трубу), добавлены защиты от `occupied == null` и от создания второго электролизёра при `routingPumpHydrogen`, а дистанция до выбранного места проверяется относительно `target`.
    - В `DuctThroughputPlanner` передан `plannedItemByTile` во все вызовы `routeRectToRect` внутри `routeDepositToTarget` и `tryBuildCollectorBus`; в `hasFreeMergeSide` исключена врезка в лоб (`d == (tRot & 3)`), добавлены проверки `FogHelper.isDiscovered` и `occupied != null`.
  - **Добыча и грани рудных стен (`OreDeposit`, `OreScanner`, `DrillSelector`, `DrillPacker`)**:
    - `OreDeposit.freeCount(Terrain)` для `WALL`/`CRUSH` переведён на учёт свободных экспонированных граней (`claimed(x, y, rot)`).
    - В `OreScanner` и `DrillSelector` добавлена проверка `Vars.world.inBounds(tx, ty)` перед `Terrain.packFace(...)` для `WallCrafter`.
    - В `DrillPacker.candKey` переиспользован `Terrain.packFace(x, y, rot)`.

## 4.5.18 — 2026-12-22
- **Переделана система восстановления базы врага — снимок всей карты сквозь туман войны и выделение области**:
  - `BaseCaptureTracker`: убраны фильтр `FogHelper.isDiscovered` и ограничение `BASE_SCAN_RADIUS = 72`. Все вражеские постройки (включая ядра, дальние форпосты и новые постройки при росте/расширении карты) накапливаются в единой глобальной карте `globalEnemySnapshot` (обновляется каждые 30 тиков, при разрушении записи не удаляются). Ключ сохранения больше не зависит от динамических размеров карты. Добавлен `snapshotInRect(...)`, формат `G|...` и расширенная сериализация `config()` (`Block`, `Boolean`, `String`, `Point2[]`, `Point2`, `Item`, `Liquid`, `UnitType`, `Integer`).
  - `BaseCapturePlanFactory`: добавлен `createForArea(...)` — строит **один цельный план** по всем запомненным вражеским постройкам и уцелевшим `Team.derelict` внутри прямоугольника в порядке зависимостей (ядро → энергия → добыча → заводы/тепло → логистика → юниты → турели → стены), пропуская `beamTower` и уже восстановленные союзные блоки; не блокирует весь план при частичной нехватке ресурсов.
  - `BaseCaptureDialog`: убраны 6 подпунктов этапов, оставлена единая кнопка **«Выделить область восстановления»** со счётчиками снимка.
  - `SelectionMode` / `ErekirAssistant`: добавлен `SelectionMode.CAPTURE_AREA` (выделение прямоугольника двумя кликами ЛКМ, отмена ПКМ/Esc) с живым превью рамки и подсветкой найденных построек (зелёный = захват `derelict`, жёлтый = восстановление).
  - `BaseCaptureTrackerTest`: добавлен тест `globalSnapshotRoundTripAndRectQuery()`.

## 4.5.17 — 2026-12-20
- **Улучшена врезка буров в единую магистраль конвейеров (`DuctThroughputPlanner`)**:
  - В `routeIntoBranch(...)` число попыток врезки в ближайшую ветку того же ресурса увеличено с `4` до `16` с предварительным пропуском зажатых со всех сторон тайлов (`hasFreeMergeSide`), чтобы соседние буры объединялись в одну линию, а не строили 4–5 параллельных конвейеров и обходных петель до ядра.
  - В `routeToTile(...)` теперь передаётся `plannedItemByTile`, а небезопасный fallback с `item = null` убран (сохраняется чистота ресурсов в магистрали).

## 4.5.16 — 2026-12-20
- **Полный запрет взаимодействия бота с лучевыми башнями (`Blocks.beamTower`)**:
  - В `PowerRouter` бот больше не строит `beamTower` (всегда использует `beamNode` с дальностью `BEAM_NODE_RANGE`) и игнорирует существующие/запланированные `beamTower` при поиске якорей, проверке покрытия и трассировке линий питания.
- **Локальные электролизёры для больших буров вместо трубы водорода через всю карту**:
  - В `LiquidThroughputPlanner` добавлен лимит `MAX_EXISTING_HYDROGEN_DIST = 40.0` тайлов: если ближайший существующий источник водорода дальше 40 тайлов, бот сначала пытается поставить локальный `electrolyzer` рядом с ближайшим источником воды (конденсатором пара, в пределах 60 тайлов), а уже к нему подключаются все соседние большие буры.

## 4.5.15 — 2026-12-20
- **Исправлен `DrillPackerTest.beamDrillLookaheadPacksTwoDrillsInsteadOfOneInMiddle()`**:
  - Боковые стены кармана (`x = 4, y = 5` и `x = 9, y = 5`) были отмечены только как `free = false`, но не `solid = true`, из-за чего луч 3-го бура пролетал слева в боковую грань `(5, 5)`. Закрыл боковые стены как `solid = true`, чтобы тест проверял строго односторонний карман шириной 4 тайла.

## 4.5.14 — 2026-12-20
- **Исправлен тест `DrillPackerTest.beamDrillLookaheadPacksTwoDrillsInsteadOfOneInMiddle()`**:
  - После перехода на учёт граней (`packFace`) буры начали корректно видеть свободную противоположную (нижнюю) грань тонкой стены толщиной в 1 тайл и ставить 3 бура вместо 2.
  - В тесте добавлена сплошная порода позади стены (`y = 4`), чтобы тест действительно проверял односторонний карман шириной 4 тайла (2 бура, покрытие 3).
  - Регрессионный тест `cornerWallBlockCanBeMinedFromPerpendicularFaces()` и остальные 231 из 232 тестов прошли в `4.5.13`.

## 4.5.13 — 2026-12-20
- **Исправлена добыча угловых рудных стен во всех настенных/лучевых бурах** (`BeamDrill` — `plasma-bore`, `large-plasma-bore`, `WallCrafter` — `cliff-crusher`, `large-cliff-crusher`):
  - `Terrain`: добавлены `Terrain.packFace(x, y, rot)` и `claimed(x, y, rot)` для учёта занятости конкретной **грани** стены вместо всего тайла целиком.
  - `OreScanner`: добавлен `collectMinedFaces(Team, Set<Long>, Set<Long>)` — фиксирует пару `(тайл стены, направление бура)`.
  - `WorldTerrain`: подключён `minedWallFaces`, переопределён `claimed(x, y, rot)`.
  - `DrillPacker`: для `BEAM` и `CRUSH` буров `plannedMinedOre` и проверка `claimed` переведены на грани (`packFace(wx, wy, rot)`). Два перпендикулярных бура больше не блокируют друг друга на угловом рудном блоке, но два бура с одной стороны по-прежнему не считают одну и ту же грань дважды.
  - `DrillSelector`: `select`, `evaluateWallCoverage` и `markPlannedTargets` переведены на учёт граней `packFace`.
  - `DrillPackerTest`: добавлен регрессионный тест `cornerWallBlockCanBeMinedFromPerpendicularFaces()`.

## 4.5.12 — 2026-12-17 (Test Compile Fix)

### Fixed
- **Stage3Defense392Test.java:32**: passed `"disperse"` (String `blockName`) instead of `50f` as the 4th argument of `ThreatMap.TurretThreat`.

---

## 4.5.11 — 2026-12-17 (Compile Error Hotfix)

### Fixed (Compile Errors)
- **DirectionLiquidBridge import package** (`LiquidRouter`, `BaseCapturePlanFactory`, `PlanPrioritizer`, `SafeBuild`): changed `mindustry.world.blocks.liquid.DirectionLiquidBridge` to `mindustry.world.blocks.distribution.DirectionLiquidBridge` (fixes 9 compile errors).
- **AutopilotController.java:216**: passed `(PowerFarmMode.AUTO, 2)` to `PowerFarmPlanFactory.create(...)`.
- **MiningPlanFactory.java:156**: passed `(team, occupiedTiles)` to `new WorldTerrain(...)`.

---

## 4.5.10 — 2026-12-17 (Audit #6 Hotfix & Repeat Verification)

### Fixed (P1)
- **DuctThroughputPlanner**: replaced back-to-back `estimateLiveDuctLoad()` + `estimateLiveDuctSurplus()` calls inside donor search with a single `analyzeLiveDuctNetwork()` call, cutting per-candidate BFS work in half.
- **DuctThroughputPlanner**: guarded flush-adjacent mixed-line tapping with `liveSurplus + 1e-4f >= minDonorRate` before placing an `UnderflowDuct`/`DuctRouter` replacement or recording the branch.

---

## 4.5.9 — 2026-12-17 (Audit #5 Hotfix)

### Fixed (P0)
- **DuctThroughputPlanner — separated physical duct load vs available consumer surplus**:
  - Added `analyzeLiveDuctNetwork()` returning `DuctNetworkStats(producedRate, consumedRate)`.
  - `estimateLiveDuctLoad()` now returns `producedRate` (physical flow) so producer merge checks (`liveLoad + rate <= DEPOSIT_MERGE_LIMIT`) can never undercount a saturated line feeding downstream consumers.
  - Added `estimateLiveDuctSurplus()` returning `max(0, producedRate - consumedRate)` and switched consumer tap sites to verify available surplus explicitly (removing the fake `0.001f` floor).

### Fixed (P1)
- **DuctThroughputPlanner — bidirectional `Blocks.ductBridge` traversal**: BFS now traverses both forward along a bridge's facing direction and backward to upstream sender bridges within `1..BRIDGE_MAX_RANGE`.

---

## 4.5.8 — 2026-12-17 (Audit #4 Hotfix)

### Fixed (P0)
- **DuctThroughputPlanner.routeBusToTarget()**: replaced the remaining item-less `GridPathfinder.routeToRect(...)` call with `GridPathfinder.routeRectToRect(..., item, plannedItemByTile)` so all duct routing calls enforce the item-purity filter.
- **DuctThroughputPlanner.estimateLiveDuctLoad()**: added `Blocks.ductBridge` span traversal (`1..BRIDGE_MAX_RANGE`) during network BFS and subtracted active downstream `GenericCrafter` item consumption from the connected network (`max(0, produced - consumed)`).

### Fixed (P1)
- **DuctThroughputPlanner**: cached `estimateLiveDuctLoad()` in local variables at `routeDepositToTarget()` and both `routeDrillOutput()` merge sites to eliminate redundant double BFS calls per candidate.
- **UnitProductionPlanFactory**: scaled live producer output rates by actual `b.efficiency` instead of crediting theoretical 100% throughput for throttled buildings.

---

## 4.5.7 — 2026-12-17 (Independent Audit Fixes)

### Fixed (P0)
- **DuctThroughputPlanner — guaranteed item-purity filter**: removed all 4 fallback routing calls that dropped `expectedItem` / passed `null` into `GridPathfinder` (`routeDepositToTarget`, `tapExistingItemLine` planned & live branches, and `routeDrillOutput`).
- **DuctThroughputPlanner.canTapPlannedBranch()**: rejected tapping planned branches with unknown source supply (`branchSupplyPerSec <= 0f`, `UNKNOWN_CAPACITY`) instead of treating them as unlimited free capacity.
- **DuctThroughputPlanner.estimateLiveDuctLoad()**: replaced the 16-tile drill-only scan and fake `0.5f` floor with a connected-network BFS across adjacent same-team Erekir duct/router/bridge/unloader/overflow/underflow tiles (capped at 400 nodes), summing active upstream drills and `GenericCrafter` producers (`efficiency > 0.05f`) and returning `0f` when no active producer feeds the line.
- **IndustryClusterPlanner**: passed the real computed `GenericCrafter` output rate (`(outAmt / (craftTime / 60f)) * count`) when registering the cluster output trunk with `ductPlanner.recordPlannedRoute(...)`.

### Fixed (P1)
- **UnitProductionPlanFactory.isProducerReady()**: required actual `b.efficiency > 0.05f` (no longer fooled by stale items sitting in a stalled building) and checked power graph satisfaction (`produced > 0.001f` and `status > 0.05f || produced >= needed`).

### Tests
- Updated `ProductionLoop440Test` to enforce `UNKNOWN_CAPACITY` rejection (`branchSupplyPerSec <= 0f`).
- Added unit tests in `DuctThroughputPlannerTest` for `UNKNOWN_CAPACITY` rejection and multi-consumer sharing up to the 75% duct cap (`11.25/s`).

---

## 4.5.6 — 2026-12-17 (Audit Cycle #3 Fixes)

### Fixed
- **AssistantBot.syncMiningStatsWithPlayer()**: reset singleton `UnitType` mining fields back to defaults before applying player-unit stats so switching units never causes permanent drift.
- **PlanExecutor.start()**: rejected starting a plan immediately on a multiplayer client (`Vars.net.client()`) when the helper bot cannot spawn, showing a clear message instead of hanging indefinitely.
- **PowerRouter**: prioritized power grids with net surplus (`produced >= needed`) over brownout grids when selecting the nearest anchor.
- **AutopilotController.updatePhase()**: gated Phase 2 and Phase 4 transitions behind tech-tree unlock checks so locked fabricators/furnaces cannot stall progression.

---

## 4.5.5 — 2026-12-17 (Audit Cycle #2 Fixes)

### Fixed
- **HeatRouter**: fixed regression introduced in 4.5.4 where `HeatRedirector` unconditionally credited `3f` heat without checking upstream input; added `countDirectPlannedHeat()` so `HeatRedirector` only contributes heat actually fed by adjacent planned heaters.
- **PlanExecutor**: removed the deferred step's `BuildPlan` from `unit.plans` when `deferStepNear(step)` succeeds so the helper unit stops retrying it immediately.
- **BaseCaptureTracker.resolveCurrentMapKey()**: included planet name and numeric sector ID in the persisted key to prevent collisions across planets and similarly named maps.

---

## 4.5.4 — 2026-12-17 (Audit Cycle #1 Fixes)

### Fixed
- **HeatRouter**: fixed `hasPlannedPowerNear()` to require orthogonal axis alignment (no diagonal `BeamNode` links), tightened `hasPlannedLiquidNear()` to require adjacency to the 3×3 `SlagHeater` footprint, and included `HeatRedirector` in `countAdjacentPlannedHeat()`.
- **PowerAuditor.planNeoplasiaReactor()**: passed `combined` (including newly planned liquid/drain steps) to `phaseLine` tapping and rejected the reactor plan instead of emitting an unstartable reactor when `phase-fabric` cannot be routed.
- **IndustryClusterPlanner.findBestSite()**: eliminated parity skipping (`r += 1`, `dx += 1`, `dy += 1`) within radius `< 8` so valid odd-offset cluster sites near the target/anchor are evaluated.
- **BaseCaptureTracker.update()**: skipped emitting `mapExpansionPending` / ghost destroyed bases when stale persisted enemy cores disappear on a fresh world (`Vars.state.tick < 60`).
- **DefensePlanFactory**: expanded water coolant support to all Erekir coolable turrets (`diffuse`, `lustre`, `afflict`, `smite`, `malign` added) and allowed auto-building coolant sources when `reinforcedPump` or `ventCondenser` is unlocked.
- **AutopilotController.update()**: added a backoff pause (`timer = -CHECK_INTERVAL_TICKS * 2f`) after `consumePartialFailure()` instead of retrying immediately every cycle.
- **ArmyCommander**: skipped `findNearestRepairPoint(...)` for full-HP non-retreating units (`hpRatio >= 0.99f`).
- **PlanExecutor**: removed optimistic `builtHere = true` on `Vars.net.client()` when sending `Call.tileConfig(...)` so steps wait for server confirmation.

---

## 4.5.3 — 2026-12-17 (Audit Hotfix Wave)

### Fixed (P0)
- **PayloadNetworkGraph.validate()**: removed `Kind.PRODUCER` and `Kind.REFABRICATOR` from the `outgoing(n.id()).isEmpty()` error check so terminal unit spawners (`tank-fabricator`..`prime-refabricator`) are no longer unconditionally flagged as `PlanStatus.BLOCKED`.
- **DefensePlanFactory.preferredAmmo()**: fixed Erekir turret ammo types (`breach`: `tungsten`/`beryllium` instead of `carbide`; `titan`: `thorium` instead of `carbide`/`oxide`; `scathe`: `carbide` instead of `surgeAlloy`/`phaseFabric`).
- **LiquidThroughputPlanner**: fixed 1-tile port gap and wrong-gas-port fallback in `tryBuildElectrolyzerAndRoute()` by placing the conduit step directly on `(portX, portY)` oriented along `portDir` and routing from there; fixed `plannedElectrolyzers` reuse to use the correct gas port (`ozone`=1, `hydrogen`=3).
- **UnitProductionPlanFactory.wireStageItemInputs()**: added `SafeBuild.canPlace(...)` / `!occupied.contains(...)` checks, `reachesPort(..., ipSlot)` validation, and step/planner/occupied rollback on port failure for steps 3 (mining) and 4 (crafting).
- **AssistantBot**: stopped 60-FPS full-map `w × h` scans when `passiveMineTarget == null` (throttled to `rescanTimer = 45f`); cleared unstoreable `unit.stack` when core storage is full so the bot no longer loops infinitely returning to core.
- **HeatRouter**: required actual `phase-fabric` line routing via `DuctThroughputPlanner.tapExistingItemLine(...)` before placing/crediting `PhaseHeater` (`15f` heat).
- **RecipeSolver**: passed shared planners in the `SurgeAlloy → Silicon` chain (skipping silicon rebuild when core has `>= 40` silicon); verified `reachesPort` + `hasValidPortDirection` on item input routes and marked connected item/liquid ports in `tempOccupied`.
- **IndustryClusterPlanner**: changed `wireThroughputInput` to return `boolean` and set `blockedByInfra = true` on input failure; passed `targetSize = 1` to `RecipeSolver.ensureItemForced` for 1×1 `(entryX, entryY)` duct tiles; kept `s=-1, d=3` open in `reserveClusterLanes` so the `!hasEntryA` fallback is not trapped.
- **MultiPortFactoryPlanner**: guarded `appendPortEntryIfAdjacent` with `SafeBuild.tileFree(port.x(), port.y())` when `Vars.world != null`; changed `hasValidPortDirection` to return `false` when an `ITEM_OUT` port has no step on it.
- **PowerRouter.isOrthogonallyConnected()**: restricted multi-tile power anchor links (e.g., 3×3 `BeamTower`) to their center axis `(a.x(), a.y())` instead of the full edge footprint.
- **PowerAuditor.hasPlannedPowerLinkNear()**: required the same planned `BeamNode`/`BeamTower` step to cover both generator and target coordinates instead of matching unrelated nodes independently.
- **GridPathfinder.wouldChainBridgesAirborne()**: walked back up to `BRIDGE_MAX_RANGE` nodes along the same direction instead of only checking 1 parent node.

### Fixed (P1 / P2)
- **AlertMonitor**: reset `neoplasiaCooldown = 0f` in `reset()`, decremented `neoplasiaCooldown` by `dt` instead of `CHECK_INTERVAL_TICKS`, and decoupled `sandBottleneck` onto its own `sandCooldown` so beryllium shortages no longer silence sand warnings.
- **PlanExecutor.queueNearbyLookahead()**: switched non-replace lookahead placement checks to `Build.validPlaceIgnoreUnits(...)` (since `blockedByExisting` is already checked above) so helper-unit overlap and existing matching `ConstructBuild` tiles no longer block lookahead.
- **SafeBuild.isReplacementAllowed() (pure overload)**: replaced fragile `"conduit"` substring match with exact Erekir/Serpulo conduit/router block names.

---

## 4.5.2
### Исправления по полному 3-трековому аудиту 4.5.1
- **Компиляция (P0)**:
  - `DefensePlanFactory.java`: добавлен недостающий `import erekirassistant.logistics.LiquidRouter;`.
  - `MiningThreatAdvisor.java`: исправлена необъявленная переменная `ore` → `minedItem`.
- **Производственный контур (P0)**:
  - `DuctThroughputPlanner.java`: убран фейковый обход `canUseSorter` (смешанные не-вплотные линии теперь строго отклоняются до реализации настроенного `Sorter`); `recordDuctTiles` записывает `Blocks.ductBridge`; `isMixedDuctLine` проверяет `Blocks.ductUnloader` наряду с `Blocks.unloader`.
  - `UnitProductionPlanFactory.java`: расширен `reserveOutputCorridor` для `UnitAssembler` на `+4` тайла; `tryPlaceAssemblerModule` исключает сторону выхода юнитов (`exitDir`); шаги добычи/крафта в `wireStageItemInputs` доводят последний тайл до `ipSlot` через `appendPortEntryIfAdjacent`.
  - `LiquidThroughputPlanner.java`: `ReinforcedPump` не коммитится, если фолбэк-подвод водорода пуст; `tryBuildElectrolyzerAndRoute` выводит `ozone` (`rot+1`) и `hydrogen` (`rot+3`) из нужных портов.
  - `PayloadNetworkGraph.java`: `large-constructor` согласован с `reinforced-payload-conveyor` (`3`), ассемблеры расширены до `5`, в `validate()` включены `PRODUCER` и `REFABRICATOR`.
- **Рантайм, безопасность, алерты и P1**:
  - `AlertMonitor.java`: отдельный `neoplasiaCooldown` (дефицит бериллия больше не глушит проверку реактора) и реальная проверка накопления `Liquids.neoplasm > 50%` вместо наличия любого `LiquidBlock`.
  - `ErekirAssistant.java` и `PlanPreviewRenderer.java`: добавлены проверки `Vars.world != null && Vars.player != null && Vars.player.team() != null`; `autopilot.onMapExpanded()` вызывается только при `autopilot.isEnabled()`.
  - `PlanExecutor.java`: `queueNearbyLookahead` теперь проверяет `FogHelper.isDiscovered` и `SafeBuild.canPlace`.
  - `DirectionLiquidBridge` добавлен во все проверки рядом с `LiquidBridge` (`SafeBuild`, `LiquidRouter`, `BaseCapturePlanFactory`, `PlanPrioritizer`); чистая перегрузка `SafeBuild.isReplacementAllowed` исправлена (`isDerelict` вместо `!sameTeam`).
  - `AutopilotController.java`: добавлена проверка `!UnitProductionPlanFactory.options().isEmpty()`.
  - `PlanPreviewDialog.java`: не копируются устаревшие индексы `dependencies`, если `PowerHeatAutoFixer` изменил число шагов.

## 4.5.1
### Хотфикс по итогам аудита 4.5.0 (compile errors + регрессии логистики, питания и добычи)
- **Ошибки компиляции**:
  - `UnitProductionPlanFactory.java`: добавлены отсутствовавшие импорты `mindustry.content.Items` и `mindustry.type.Item`.
  - `ConnectPlanFactory.java`: заменён несуществующий `mindustry.world.blocks.distribution.DirectionLiquidBridge.DuctBridgeBuild` на `mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild`.
- **Граф payload и зазоры (`PayloadNetworkGraph`, `SafeBuild`)**:
  - `PayloadNetworkGraph.validate()` проверяет достижимость до любого валидного приёмника (`ASSEMBLER`, `REFABRICATOR`, `LOADER`, `MASS_DRIVER`, `UNLOADER`), убирая ложные ошибки на смешанных базах.
  - `SafeBuild.canPlaceWithBuffer` больше не отклоняет природные стены (`t.solid()`) и лёгкую инфраструктуру (`duct`, `conduit`, `beamNode`, роутеры/мосты) в буферном кольце.
- **Производство юнитов и питание (`UnitProductionPlanFactory`)**:
  - `tryPlaceAssemblerModule` теперь копирует в `occupied` весь `trialOcc` и полные габариты генераторов/башен вместо одного центрального тайла.
  - `planAssemblerPayloads` пробует все свободные стороны `feedRots`, не коммитит сиротские генераторы при ошибке `routePowerToRect` и полностью откатывает подконструкцию (`occupied`, `allSteps`, `dependencies`, `ductPlanner`, `liquidPlanner`) при сбое питания или `wireStageItemInputs`.
  - `isProducerReady` больше не отбраковывает готовые заводы и буры с заполненным выходным буфером (`efficiency == 0f`, но `items.total() > 0`).
- **Логистика и пропускная способность (`DuctThroughputPlanner`)**:
  - `isMixedDuctLine` проверяет реальную связность/ротацию дактов и следует по `DirectionBridgeBuild.findLink()`, исключая ложные срабатывания на параллельных линиях.
  - `collectLiveDuctsCarryingItem` корректно обрабатывает `Blocks.ductBridge` (не как 3-сторонний роутер) и переходит по `findLink()`; `isStraightLiveDuct` проверяет выравнивание `armoredDuct` и `ductBridge`.
  - В `tapExistingItemLine` убрана инверсия `SHARE_LOAD_THRESHOLD - liveLoad`; для живых ответвлений записывается реальный `Math.max(0.001f, Math.min(SHARE_LOAD_THRESHOLD, liveLoad))`.
  - В `routeDrillOutput` добавлены проверки `DEPOSIT_MERGE_LIMIT` на живых слияниях и передача `item` в `estimateDrillRate`; в `routeDepositToTarget` фолбэк-слияние сохраняет `fallbackLiveLoad`; `findNearestBranchForTarget` игнорирует 1-тайловые `flushBranch`.
- **Добыча (`MiningPlanFactory`)**:
  - Исправлен скоринг `filterItem != null`: учитывает `freeCount(terrain)`, все 3 типа `OreDeposit.Kind` (`WALL`, `CRUSH`, `FLOOR`), реальные потайловые скорости (`0.375` / `0.545` / `0.1667` / `0.0833`) и согласованный `estDrills`.
  - `createForDemand` подбирает скорость под тип руды (`sand` → `cliffCrusher`/`largeCliffCrusher`, стенные руды → `plasmaBore`/`largePlasmaBore`, пол → `impactDrill`/`eruptionDrill`).

## 4.5.0
### Исправления по жёсткому 3-трековому аудиту 4.4.0 (пропускная способность, чистота линий, геометрия и питание цехов)
- **Пропускная способность и чистота линий (`DuctThroughputPlanner`)**:
  - `isDuctFamily` теперь включает `Blocks.ductBridge`.
  - `isMixedDuctLine` расширен до `512` шагов с полным обходом ортогональных соседей дакт-сети; `PayloadUnloader`, `MassDriver` и ненастроенный `Blocks.unloader` безусловно помечаются как смешанные источники.
  - `findNearestMatchingDuct` теперь отсеивает смешанные линии через `!isMixedDuctLine(b, item, team)`.
  - В `tapExistingItemLine` исправлен расчёт остаточной пропускной способности запланированной ветки (`prevRemaining = supplyPerSec - reservedPerSec`), добавлен учёт потребления для `mixed && flushToTarget`, а для ответвлений от живых линий передаётся реальный остаток `SHARE_LOAD_THRESHOLD - liveLoad` вместо `liveLoad`.
  - В `routeDepositToTarget` и `routeDrillOutput` слияние веток синхронно увеличивает `supplyPerSec += rate` вместе с `loadPerSec += rate`, а живые слияния инициализируют `reservedPerSec = liveLoad` вместо `0f` / `rate * 2f`.
- **Геометрия и проверка зазоров (`SafeBuild`)**:
  - `SafeBuild.canPlaceWithBuffer` теперь проверяет не только `reserved`, но и реальные постройки (`t.build != null`) и твёрдый рельеф (`t.solid()`) в буферном кольце.
- **Питание и реальные скорости рецептов (`UnitProductionPlanFactory`, `ConnectPlanFactory`, `PayloadNetworkGraph`)**:
  - Добавлены `computeInputDemandPerSec(ItemStack, Block, int)` (читает реальные `UnitFactory.plans.time`, `Reconstructor.constructTime`, `GenericCrafter.craftTime`) и `estimateProducerOutputRate(Block, Item)` вместо хардкода `SHARE_LOAD_THRESHOLD`.
  - `wireStageItemInputs` перегружен с `(Block factory, int planIndex)` и обновлён на всех 3 точках вызова.
  - В `tryPlaceAssemblerModule` фиксация `markFootprint` и `outSteps.add(step)` выполняется только после успешной прокладки питания (с перебором всех 4 сторон и резервным `PowerAuditor.planPowerSource`).
  - В `planAssemblerPayloads` конструкторы и суб-фабрики проверяют результат `PowerRouter.routePowerToRect` с фолбэком на `PowerAuditor.planPowerSource` и `allOk = false` при отказе.
  - `PayloadNetworkGraph.validate()` теперь реально вызывает `reachesTarget(...)` до узлов `ASSEMBLER`.
  - `ConnectPlanFactory.routeItemFromNearestProducer` фильтрует производителей через `UnitProductionPlanFactory.isProducerReady(b)`.
- **Интеграция 4.3.0-хелперов (`DrillSpec`, `DrillPacker`, `MiningPlanFactory`)**:
  - Добавлена перегрузка `DrillSpec.effectiveRatePerSec(String, double, double, boolean)` для дробного покрытия крашеров; `DrillPacker.packGreedy` использует её напрямую.
  - `MiningPlanFactory` теперь использует `scoreDepositSystem(...)` при сортировке месторождений по конкретной руде и `DrillSpec.effectiveRatePerSec(...)` в `createForDemand(...)`.

# Erekir Assistant — Полный Changelog (1.9.19 – 4.5.2)


Хронологическая история всех изменений проекта от ранних версий до актуального релиза.


# Erekir Assistant 1.9.19

## Исправления

- Объединены режимы выбора цели на карте в `SelectionModeState` / `SelectionMode`. Одновременно активен только один режим.
- `PlanExecutor` не засчитывает совпадающий блок чужой команды как выполненный шаг.
- Добавлен `PlanExecutionOutcome`: успешное и частичное завершение теперь различаются.
- Частично выполненный план отображается как частичный; автопилот приостанавливается вместо запуска следующей задачи.
- Синхронизированы версии `mod.json`, Gradle, README и сообщения загрузки.

## Тесты

- Добавлены тесты для атомарного переключения режимов выбора.
- Добавлен тест классификации результата плана.
- Быстрые проверки независимых Java-классов выполнены.

## Ограничения проверки

Полная сборка `gradle clean test jar` и запуск на Mindustry v8 build 160.4 не выполнялись: в среде отсутствуют Gradle и зависимость Mindustry core. Проверка конфигурации построек, графа зависимостей и остальные пункты `TZ_EREKIR_DEEP_AUDIT.md` остаются в работе.

# Erekir Assistant 1.9.20

## Исправления

- `PlanStep.configMatches()` сравнивает конфигурации, включая массивы.
- `PlanExecutor` проверяет реальную конфигурацию готовой постройки вместе с блоком, командой, координатами якоря и поворотом.
- BuildPlan текущего шага определяется по координатам, блоку, повороту и конфигурации; прогресс больше не берётся из очереди вслепую.
- Глобальная сортировка по типу блока отключена. Пока у шагов нет явных зависимостей, сохраняется исходный порядок планировщика.

## Тесты

- Добавлены проверки конфигураций и сохранения порядка шагов.

## Не проверено

Полная сборка `gradle clean test jar` и игровой smoke test Mindustry v8 build 160.4 не выполнены: Gradle и Mindustry core отсутствуют в среде. Требуется проверить API `Building.config()` и поведение очереди BuildPlan на целевой сборке.

# Erekir Assistant 1.9.21 — PlanDependencyGraph

## Реализовано

- Добавлены `DependencyType`, `PlanDependency`, `PlanDependencyGraph`,
  `PlanGraphValidator` и `PlanScheduler`.
- Направление ребра: prerequisite → dependent.
- Типы связей: `RESOURCE`, `POWER`, `LIQUID`, `HEAT`, `PAYLOAD`,
  `OUTPUT`, `SPATIAL`.
- Проверяются отсутствующие индексы шагов, самозависимости и циклы.
- Стабильная топологическая сортировка выбирает минимальный исходный индекс
  среди шагов, чьи зависимости уже выполнены.
- `AssistantPlan` хранит рёбра, а `PlanExecutor` использует DAG при построении
  очереди. Старые фабрики пока не добавляют рёбра, поэтому их порядок не меняется.
- Исправлена ссылка в `PROJECT_HANDOFF.txt`: используется фактический файл
  `TZ_EREKIR_FULL_AUDIT.md`.

## Ограничения

Автоматическое извлечение зависимостей из конкретных схем, рецептов,
энергетических/жидкостных сетей и транспортных маршрутов не входит в этот этап.
Следующий проход должен добавить явные рёбра в фабрики добычи, производства,
обороны и юнитов, сопровождая каждую связь тестом.

## Проверка

Локальный Java smoke test DAG прошёл: топологический порядок, обнаружение цикла
и сохранение порядка независимых шагов. Полный `gradle clean test jar` не запускался:
Gradle отсутствует в среде. Игровая проверка на Mindustry v160.4 не выполнялась.


## Дополнение 1.9.21.1 — интеграция DAG в производство

- `MiningPlanFactory.createCraftedPlan` теперь связывает явно запланированные
  шаги электроснабжения с заводом через `POWER`.
- Шаги добычи/подачи входных предметов связываются с заводом через `RESOURCE`.
- Шаги подвода технологической жидкости связываются с заводом через `LIQUID`.
- Шаги вывода готовой продукции зависят от размещения завода через `OUTPUT`.
- Связи создаются по фактическим диапазонам добавленных шагов; отсутствующие
  источники и неудачные маршруты не маскируются фиктивными зависимостями.
- Остальные фабрики пока не размечены; следующими идут добыча, оборона и юниты.

- В обычном `MiningPlanFactory` добавлены связи `POWER`/`LIQUID` от реально
  спланированных подключений к соответствующему буру и `OUTPUT` от буров к
  шагам отвода добытого ресурса. Для `autoConnect=false` связи маршрута не
  создаются, поскольку маршрут в этом режиме не входит в план.
- Особая цепочка с песком и автоматически размещаемой кремниевой дуговой печью
  пока не размечена полностью и отдельно отмечена в ТЗ как незавершённая.


## 1.9.21.2 — Unit production dependencies

- Added `PAYLOAD` dependencies between successive factory stages and their
  planned payload conveyor steps in `UnitProductionPlanFactory`.
- Added `RESOURCE`, `LIQUID`, and `POWER` prerequisite edges for infrastructure
  steps actually appended by recipe, fluid, and power planning helpers.
- Added focused unit tests for multi-stage payload ordering and single-stage
  plans. These tests are present in source; execution is not claimed.
- Updated the audit checklist with code-implemented and still-pending items.

- Continued partial DAG integration in `UnitProductionPlanFactory`: incoming
  item routes are now prerequisites of the relevant factory stage.
- Added partial defense dependencies: power, liquid, heat, and ammo route steps
  precede the corresponding turret step.
- Added focused source tests for defense dependency edge generation.


## 1.9.21.3 — payload и вспомогательные зависимости

- Добавлены DAG-связи для constructor/payload-входов сборочного цеха и
  вложенных цепочек производства юнитов.
- Добавлены POWER prerequisites для регенератора, ударной башни и радара.
- Размечена основная цепочка песок → кремниевая дуговая печь → вывод кремния,
  включая фактически добавленные силовые и графитовые шаги.
- Добавлены unit-тесты helper-а payload-зависимостей сборочного цеха.
- Сборка, JUnit и игровая проверка не подтверждены.


## 1.9.21.4 — DAG integration test source

- Добавлен интеграционный тест конвейера AssistantPlan → граф зависимостей →
  стабильная топологическая очередь.
- Добавлена проверка отклонения циклического графа.
- Выполнение тестов и сборка не подтверждены.

## Изменения 1.9.22.1 — Infrastructure Validation (первый проход)

- Добавлен `InfrastructureValidator`: структурная проверка пересечений footprint
  построек в одном плане с учётом `Block.size` и `Block.sizeOffset`.
- `AssistantPlan.canExecute()` отклоняет план, если footprint двух шагов
  пересекаются или для шага не удалось определить footprint.
- Добавлены JUnit-тесты на непересекающиеся соседние блоки, пересечение блоков
  разного размера и отсутствие геометрии.
- Проверка terrain/build rules, портов, направлений и непрерывности транспортных
  маршрутов ещё не реализована этим выпуском.
- Выполнение Gradle/JUnit и проверка в игре не подтверждены.

## 2.0.0-beta.2
- InfrastructureValidator теперь отказывает в world-placement validation,
  если план непустой, но игровой мир ещё не загружен (fail-closed вместо
  ошибочного успешного результата).


## 2.0.0-beta.3
- Добавлен сбор причин отказа `AssistantPlan.validationErrors()`.
- Причины отказа выводятся в `PlanPreviewDialog`; подтверждение недоступно,
  пока список ошибок не пуст.
- Gradle/JUnit и игровое поведение не проверены.

# Changelog 2.0.0

## Этап 1: Стабилизация ядра, валидация и DAG
- Исправлена синтаксическая ошибка в `PlanPrioritizer.java` (литеральные `\n` в методе `sort(PlanDependencyGraph)`).
- Обновлён `InfrastructureValidator`:
  - `validateFootprints` теперь корректно разрешает преднамеренную замену (`SafeBuild.REPLACE_MARK`, например апгрейд дакта/трубы в маршрутизатор) поверх более раннего шага на той же клетке.
  - `validateWorldPlacement` дополнен проверкой `Build.validPlace` при активной игре.
- Добавлен тест `allowsDeliberateReplacementOverEarlierStepOnSameTile` в `InfrastructureValidatorTest`.

## Этап 2: Закрытие P0-логистики, энергетики, тепла и рецептов
- **Жидкостная логистика (`LiquidRouter`, `LiquidThroughputPlanner`, P0.2, P0.4, P1.17)**:
  - Распознавание существующих производителей жидкостей (включая `VentCondenser`, `ReinforcedPump`, `GenericCrafter` с `outputLiquid`/`outputLiquids`), даже если их внутренний буфер пуст.
  - Добавлена авто-постройка `CyanogenSynthesizer` (`arkycite` + `ozone` + питание) для цианогена и `AtmosphericConcentrator` (`heat` + питание) для азота.
  - Исправлен атомарный откат при нехватке воды для `Electrolyzer`.
- **Электросеть (`PowerRouter`, `PowerAuditor`, `ConnectPlanFactory`, P0.5)**:
  - `PowerRouter` распознаёт запланированные генераторы в `plannedSteps` как целевые якоря для развёртывания сети «с нуля».
  - `ConnectPlanFactory` передаёт накопленный `allSteps` в `PowerRouter` и `LiquidThroughputPlanner`.
- **Отвод неоплазмы (`PowerAuditor`, P0.3)**:
  - Для `NeoplasiaReactor` вместо 1 клетки трубы строится линия отвода на 3–6 клеток по свободной стороне; если отвод невозможен, реактор не планируется.
- **Тепловая сеть (`HeatRouter`, P0.6)**:
  - Переведён на точную проверку направленного контакта выходной грани (`outputsHeatToRect`) с учётом `rotation` и `sizeOffset`.
  - Учитываются уже построенные на карте источники тепла, поддержаны кластеры через `HeatRedirector` и откат при нехватке тепла.
- **Производственные цепочки (`RecipeSolver`, P0.1)**:
  - `tryAddProducer` работает атомарно с откатом, проверяет и подводит питание, тепло, обязательные жидкости, а также пытается подключить/добыть входные предметы и вывести продукцию.

## Этап 3: Верификация, разведка и эндгейм-автопилот
- **Разведка (`ReconPlanFactory`, P1.18)**: исправлено резервирование полного footprint'а `3x3` для `Radar` и защищённых клеток `SafeBuild.protectedTiles`.
- **Исполнение (`PlanExecutor`, P1.9)**: при несовпадении `config()` у уже стоящего блока вызывается `tile.build.configure(step.config())` вместо пропуска шага.
- **Автопилот (`AutopilotController`, P1.12)**: добавлена 5-я фаза (`runPhase5EndgameT3ToT5`) для развития до Т3–Т5 юнитов, усиления обороны и крафта поздних ресурсов (`carbide`, `phaseFabric`).

# Changelog 2.0.1

## Логистика Эрекира (без выгрузки из ядра)
- Полностью удалена логика `ductUnloader` и попытки выгрузки ресурсов из ядра (на Эрекире ядро не поддерживает разгрузку).
- `DuctThroughputPlanner` распознаёт дакты, питаемые активными заводами и бурами, даже на пустых тиках, и учитывает новые запланированные маршруты (`recordPlannedRoute`).
- `MiningPlanFactory.wireInputToFactory`: при разработке новой жилы прокладывается единая магистраль к ядру (кроме песка) с ответвлением через `DuctRouter` к потребителю (конструктору, заводу или турели).

## Оборона и выбор турелей
- Добавлен диалог `DefenseSetupDialog` для настройки обороны:
  - Выбор варианта рубежа (`DefensePreset`: `FULL_LINE`, `BATTERY`, `OUTPOST`).
  - Выбор турели (Авто или конкретная турель Эрекира: Брешь, Рассеиватель, Сублимат, Титан, Разброс, Кара, Блеск, Скат, Злоба) с отображением статуса открытия и требуемого ресурса.
  - Выбор между авто-позиционированием в узком проходе и ручным выбором области на карте.
- Ориентация рубежа (`orientPassDirection`, `rayToSolid`): стены автоматически выстраиваются поперёк самого узкого прохода от скалы до скалы и поворачиваются лицом к угрозе; турели поворачиваются в сторону врага.
- Подвод боеприпасов, жидкостей, тепла и энергии теперь выполняется ко всем турелям рубежа по общей логике Эрекира (ответвление от существующей линии, от ближайшего завода/бура, разработка жилы с магистралью или постройка производства через `RecipeSolver.ensureItemForced`).

# Changelog 2.0.2

## ИИ-советник обороны (дополнение к базовой логике)
- Добавлен `NeuralDefenseAdvisor` — лёгкая нейросеть 7->10->1 (по аналогии с `NeuralRouteAdvisor`) для оценки позиции рубежа обороны (ширина прохода, дистанция до угрозы и ядра, место за стеной, близость ресурсов, зона поражения вражеских турелей, перекрытие скалами) и выбора турели Эрекира (готовность боеприпасов, дальность, энергия, тепло, AoE и воздушная угроза).
- При выключении тумблера «Нейро-ИИ (маршрут и оборона)» в главном меню `NeuralDefenseAdvisor` возвращает `0.0`, и бот полностью опирается на детерминированный расчёт узкого прохода и подбор турелей.
- Кнопка «Сбросить нейро-веса» сбрасывает веса как маршрутизации, так и обороны.

# Changelog 2.0.3

## Исправления маршрутизации конвейеров (дактов)
- `GridPathfinder`: учёт типов ресурсов уже запланированных в этом же плане дактов (`plannedItemByTile`) и проверка источника пустых живых дактов, чтобы разнородные линии не пересекались и не смешивались.
- `GridPathfinder`: защита от случайного перелинковывания сонаправленных `ductBridge` в радиусе 4 тайлов (`hasCollinearBridgeConflict`).
- `DuctThroughputPlanner.tapExistingItemLine`: ответвление от `DuctRouter`/`underflowDuct` теперь всегда начинается только с боковых выходов роутера (никогда с тыльного входа), сам тайл роутера резервируется в `occupied` и исключается из повторного выбора.
- `DuctThroughputPlanner.tryBuildCollectorBus`: убраны «дыры» в сборной шине буров и дублирующийся вызов маршрутизации, добавлен запасной старт от последнего тайла шины.
- `DuctThroughputPlanner.findNearestMatchingDuct`: буры при выводе в ядро больше не врезаются в дакты, ведущие в тупик или в локальные заводы/турели.
- `MiningPlanFactory`, `RecipeSolver`, `ConnectPlanFactory`: все проложенные выходные линии регистрируются через `recordPlannedRoute`.
- `PlanExecutor.rerouteBlockedStep`: при автообходе заблокированного тайла обновляется поворот предыдущего дакта и сохраняется непрерывность стыка.

# Changelog 2.0.4

## Примечание о режиме игры
- В `README.md` и `PROJECT_HANDOFF.txt` зафиксировано, что мод пока предназначен только для одиночной игры (мультиплеер временно не поддерживается).

## Исправления (одиночная игра)
- `GridPathfinder` + `LiquidRouter` + `LiquidThroughputPlanner`: добавлена защита от смешивания разных жидкостей (вода, озон, шлак, аркицит, азот, водород, цианоген) на соседних `reinforcedConduit`.
- `LiquidRouter.tryPlaceVentCondenserAndRoute`: конденсатор больше не ставится в план без доступного питания (`PowerRouter.isNearExistingPower`).
- `UnitProductionPlanFactory.supplyItemsForBuilding`: источником ресурсов выбираются только реальные производители (заводы и буры, исключены соседние конструкторы/фабрики), а проложенный маршрут регистрируется в `ductPlanner.recordPlannedRoute`.
- `PlanExecutor.deferStepNear`: отложенные при нехватке ресурсов или помехе юнитами шаги сдвигаются на 5 позиций вперёд вместо переноса в самый конец очереди, сохраняя порядок зависимостей.

# Changelog 2.0.7

## Исправление установки `DuctRouter` (`DuctThroughputPlanner`)
- `DuctRouter` / `underflowDuct` больше не ставятся на угловых поворотах и концах дактов (проверка строгого прямого участка `prev -> cur -> next` с входом с тыла для как запланированных, так и живых линий).
- Перед установкой роутера проверяются все 3 его выходных стороны (`front`, `left`, `right`): роутер не ставится рядом с чужими дактами других ресурсов и не ставится впритык к другому роутеру/переливу.

# Changelog 2.0.8

## Проход для войск и защитный килл-коридор в обороне (`DefensePlanFactory`)
- Если открыта дверь/ворота Эрекира (`pickErekirDoor()`), в центре рубежа ставятся ворота для свободного выхода своих войск.
- Если дверь ещё не исследована (ранняя стадия), в центре стены оставляется проход шириной 2+ блока, а за ним возводится защитный коридор из боковых стен (`corridorDepth = 5`) — турели размещаются по флангам и в глубине коридора под прикрытием стен, чтобы враги попадали под перекрёстный огонь и не могли зайти к турелям сбоку, а свои войска свободно выходили наружу.

# Changelog 2.0.13

## Локальная энергия у нового ядра (`PowerAuditor`)
- Добавлена проверка `PowerAuditor.needsLocalPower(x, y, team, extraPower, plannedSteps)` в радиусе 46 тайлов: при строительстве у нового/удалённого ядра бот больше не ориентируется на профицит энергии у старого ядра и ставит локальный генератор.

## Система печек, разделение добычи песка и выбор места (`MiningPlanFactory`, `MiningSetupDialog`)
- В окне развития ресурсов добавлен выбор количества печей/заводов в системе (`1 | 2 | 3 | 4`) и переключатель «Место для печек/заводов: Авто / Указать на карте».
- Для систем из 2+ печей (`planIndustryCluster`) корпус и коридоры резервируются заранее: вывод продукции идёт единым каналом к ядру сверху, а два входа (`песок` и `графит`) разводятся по разным линиям с перепрыгиванием через `DuctBridge` без смешивания.
- Добыча песка (`Items.sand`) отделена от автопостройки печек: ближайшие буры песка ведут единый маршрут к ближайшей системе печек.

## Маршрутизаторы (`DuctThroughputPlanner`)
- Ужесточена проверка `canPlaceRouterSafely` и `isStraightLiveDuct`: запрещён выброс вбок в существующие постройки/дакты и петлевой возврат ветки в тыл/фронт собственного маршрутизатора.

# Erekir Assistant 2.0.16

## Исправления ошибок и нестыковок с механиками Эрекира
- **Добыча руд (исправлен сбой из 2.0.15)**: `MiningSetupDialog.addOreButton` снова вызывает `MiningPlanFactory.create(...)` вместо `createCraftedPlan(...)`, благодаря чему кнопки «Бериллий», «Графит», «Вольфрам», «Торий» и «Песок» больше не выдают ошибку «Неизвестный тип производства».
- **Выбор места для системы печек/заводов на карте**: в `ErekirAssistant.handleWorldInput()` добавлена обработка режима `SelectionMode.INDUSTRY`.
- **Бессмертный бот больше не прячется к начальному ядру**: отключено отступление `dangerRetreating` / `isDangerNear` в `PlanExecutor` и `AssistantBot` — неуязвимый (`targetable = false`, `hittable = false`, `killable = false`) бот-помощник продолжает строить без бегства к ядру при виде врагов.
- **Ненастраиваемые дакты и мосты (`Duct` / `DuctBridge`)**: убрана передача `Item` в `PlanStep.config()` для `Blocks.duct` и `Blocks.ductBridge` в `MiningPlanFactory.planIndustryCluster` и `DuctThroughputPlanner`, а `PlanExecutor` теперь проверяет и применяет `config()` только если `block.configurable == true`. Это устраняет зависания по 12 секунд на каждом участке конвейера и пропуски шагов.
- **Корректный расчёт энергопокрытия и занятых клеток**:
  - `PowerRouter.isNearExistingPower(...)` теперь проверяет весь прямоугольник здания и дальность `BeamNode` через `isAlreadyCovered`, а не одну центральную клетку в радиусе 6.
  - `PlanExecutor.verifyAndHealPlan(...)` резервирует полный размер (`size x size`) каждого здания в `occupied`, чтобы аварийная прокладка энергии/дактов не накладывалась на многоклеточные постройки.
- **ПВО-турель `Disperse` в автовыборе**: `DefensePlanFactory.pickTurretWithAi(...)` больше не выбирает сугубо противовоздушную турель `Disperse` для наземной обороны, если в воздухе нет вражеских юнитов.

## Улучшения взаимодействия (UX)
- **HUD-индикатор режима выбора на карте**: при активном выборе цели (`CONNECT`, `ARMY`, `MINING`, `DEFENSE`, `INDUSTRY`) под кнопкой «Помощник» отображается подсказка текущего режима и кнопка «Отменить выбор».
- **Подсветка курсора на карте**: во время выбора точки на карте вокруг тайла под курсором рисуется акцентное кольцо.

# Erekir Assistant 2.0.17

## Улучшения добычи и логистики
- **Остановка навязывания лишнего полупустого бура (`DrillPacker`):** после размещения хотя бы одного полного бура на месторождении дополнительные буры размером `2x2+` больше не ставятся ради 1 оставшейся клетки руды (`coverage < 2`), чтобы не плодить кривые и малоэффективные пристройки. Усилен приоритет ровного выравнивания буров вдоль стены.
- **Прокладка дактов до узлов энергии (`MiningPlanFactory`):** теперь сначала планируются жидкости и прямой маршрут выводящего дакта от буров, а уже затем `PowerRouter` расставляет `BeamNode` вокруг — узлы энергии больше не перекрывают прямой выход дакта вниз/в сторону.
- **Слияние с ближайшей существующей линией того же ресурса (`DuctThroughputPlanner`):** `findNearestMatchingDuct` теперь трассирует всю связанную ветку живого дакта (включая временно пустые сегменты между порциями ресурса), благодаря чему соседние буры подключаются напрямую к ближайшему участку уже идущей магистрали, а не строят мост через неё и длинный обход.
- **Угловые стенные жилы (`DrillPacker`):** добавлен перебор стартовых ориентаций (`rot = 0..3`) и приоритет меньшего числа буров при равном охвате руды, чтобы угловые жилы корректно застраивались с двух сторон полными бурами вместо трёх неполных с одной стороны.

# Erekir Assistant 2.0.19

## Исправления сборки, жидкостей и логистики песка
- **Версия `.jar` из `mod.json` (`build.gradle`):** Gradle теперь автоматически считывает `version` из `mod.json`, поэтому собранный файл всегда называется `ErekirAssistant-2.0.19.jar` вместо устаревшего `2.0.12`.
- **Только обязательные жидкости (`ConnectPlanFactory`, `MiningPlanFactory`, `DefensePlanFactory`):**
  - `ConnectPlanFactory.extractNeededLiquids` теперь игнорирует необязательные/бустерные потребители (`c.optional || c.booster`), чтобы не подводить воду и водород к блокам, которым они не обязательны.
  - `MiningPlanFactory.routeDrillLiquids` больше не тянет необязательный водород к `PlasmaBore` и необязательную воду к `CliffCrusher` (подводит только обязательные: воду к `ImpactDrill` и водород к `LargePlasmaBore`, `EruptionDrill`, `LargeCliffCrusher`).
  - `DefensePlanFactory` больше не тянет необязательное водяное охлаждение к `Titan`, `Scathe` и `Lustre` (оставлены только обязательные: `озон` для `Sublimate` и `водород` для `Titan`).
- **Песок больше никогда не направляется в ядро (`MiningPlanFactory`):** если на карте нет кремниевой печи или фазового синтезатора, буры песка строятся без вывода в ядро и с предупреждением, чтобы не забивать ядро непригодным для него ресурсом.
- **Исправлен краш `NullPointerException` в `PlanExecutor.update:138`:** проверка `tile.build != null` теперь выполняется строго до вызова `tile.build.config()`.

# Erekir Assistant 2.1.0

## Поздние этапы игры: Энергофермы, Тепло и Вариативная оборона
- **Компактные энергофермы Эрекира (`PowerFarmPlanFactory`, `PowerSetupDialog`):**
  - Новый пункт меню **«Энергофермы Эрекира»** с выбором количества генераторов (1–4) и режима:
    - **Авто:** выбирает лучшую доступную связку (Пиролиз → Камера сгорания → Выходы пара).
    - **Аркицит + Шлак (`PyrolysisGenerator`):** компактная линейка 3×3 с общим нижним коллектором аркицита, верхним коллектором шлака (`ReinforcedConduit` + `ReinforcedLiquidRouter`) и общим подключением энергии.
    - **Аркицит + Озон (`ChemicalCombustionChamber`):** компактная линейка 3×3 с нижним коллектором аркицита, верхним коллектором озона и авто-постройкой электролизера с водой при необходимости.
    - **Выходы пара (`TurbineCondenser`):** автоматическое покрытие ближайших свободных паровых выходов.
  - `PowerAuditor.planFuelGenerator` теперь использует `LiquidThroughputPlanner`, чтобы при автопостройке `ChemicalCombustionChamber` озон мог автоматически обеспечиваться через новый электролизер.
- **Прогрессивная система тепла (`HeatRouter`):**
  - Добавлена поддержка всех этапов тепловых блоков Эрекира по мере открытия:
    - `PhaseHeater` (2×2, 15 тепла) при наличии фазовой ткани в ядре (`>= 20`).
    - `SlagHeater` (3×3, 8 тепла, без затрат энергии) при наличии источника шлака.
    - `ElectricHeater` (2×2, 3 тепла) и `HeatRedirector` в качестве базового варианта и для добора остатка тепла.
- **Вариативность обороны и ИИ-расстановка турелей (`DefensePlanFactory`, `DefenseSetupDialog`):**
  - Добавлены 3 новых тактических пресета обороны (всего 6): **«Эшелонированный бастион»** (2 линии турелей), **«Огневой мешок»** (фланговые стены + перекрёстный огонь) и **«ПВО-зонтик»** (`Disperse` + радар).
  - Добавлен выбор ИИ-формации турелей (`LINE`, `TWO_TIER_ECHELON`, `FLANKING_KILL_BOX`, `ANTI_AIR_CLUSTER`) с учётом ширины прохода и дальнобойности турелей.

# Erekir Assistant 2.1.1

## Исправление подвода ресурсов в систему печек/заводов (`MiningPlanFactory.planIndustryCluster`)
- **Открытый вход в магистрали печек:** убрана лишняя блокировка `minColX - 1` в `occupied`, из-за которой `GridPathfinder` не мог дотянуть песок и графит до первого `DuctRouter`.
- **Выделенные входные секции:** перед первым `DuctRouter` каждой входной линии добавлен прямой входной дакт (`rot = 0`) со свободным подходом слева/снизу.
- **Чистые углы вместо лишнего маршрутизатора:** на последней печи в ряду вместо `DuctRouter` ставится обычный поворотный дакт вверх (`rot = 1`).

# Erekir Assistant 2.1.2

## Исправление наложения шагов и подачи графита в печки (`MiningPlanFactory`)
- **Устранено перекрытие шагов (ошибка `steps X and Y overlap`):** в `planIndustryCluster` входные коллекторы (`inAEntryX`, `inBEntryX`) теперь резервируются до прокладки выводного канала в ядро и энергосети, поэтому выводной дакт больше не накладывается на входной узел печей.
- **Прямая подача графита в завод (`wireInputToFactory`):** при постройке новых буров для печи/завода ресурс теперь ведётся напрямую к входной магистрали завода, а не в ядро.
- **Полная выработка стеновых жил (`DrillPacker`)**: ограничение `c.coverage < 2` для дополнительных буров оставлено только для напольных буров (`FLOOR`), чтобы лучевые (`PlasmaBore`) и дробильные буры не оставляли недобытые крайние/боковые тайлы стены (например, справа от уступа).

# Erekir Assistant 2.2.0

- **Отдельный модуль «ИИ-командир (Gemini)» (`erekirassistant.ai`)**:
  - `GeminiConfig`: локальное хранение API-ключа, выбранной модели (`gemini-2.5-flash`, `gemini-2.5-pro`, `gemini-2.0-flash`) в `Core.settings` (без хардкода ключа в коде).
  - `SectorSnapshotBuilder`: компактный JSON-снимок сектора Эрекира (ресурсы в ядре, баланс энергии, постройки, открытые технологии, свободные жилы руд, угрозы).
  - `GeminiClient`: асинхронный HTTP-клиент к Gemini `generateContent` API со строгим JSON-выводом (`responseMimeType: application/json`), не блокирующий игровой поток.
  - `GeminiPlanDispatcher`: транслирует стратегические решения Gemini в планы существующих Java-фабрик (`MiningPlanFactory`, `PowerFarmPlanFactory`, `DefensePlanFactory`, `UnitProductionPlanFactory`, `RepairPlanFactory`, `ReconPlanFactory`) с сохранением всей геометрической логики (`DrillPacker`, `GridPathfinder`, `PlanGraphValidator`).
  - `GeminiAutopilotController`: отдельный ИИ-автопилот на базе Gemini API; классический `AutopilotController` и `NeuralRouteAdvisor` полностью сохранены без изменений.
  - `GeminiCommandDialog`: окно в главном меню мода для текстовых команд на русском, настройки API-ключа, проверки связи и включения отдельного ИИ-автопилота.

# Erekir Assistant 2.3.0

- **Сверка с Mindustry v8 Эрекир (`ErekirRules`)**:
  - Добавлен `ErekirRules` для динамического чтения обязательных потребителей (`!c.optional && !c.booster`), проверки допустимости установки/замены блоков (`Build.validPlace` / `Block.canReplace`) и строгой фильтрации контента Эрекира.
- **Оптимизация конвейеров и логистики (`GridPathfinder`, `DuctThroughputPlanner`)**:
  - Увеличен штраф за лишние повороты (`0.35`) и мосты (`9.5`), чтобы трассы строились прямыми линиями и не спамили `duct-bridge` без реального препятствия.
  - Добавлена проверка чужих входов на точке приземления моста (`hasForeignDuctInput` / `hasForeignConduitInput`).
  - Улучшено подключение коллекторной шины буров к существующим линиям того же ресурса с учётом пропускной способности.
- **Переработка меню (`AssistantDialog`)**:
  - Главное меню разделено на 4 понятные категории: *Добыча и производство*, *Оборона и армия*, *Обслуживание и схемы*, *Автоматизация и ИИ* (чёткое разделение классического Java-автопилота, нейро-оптимизации и Gemini API).
- **Визуал и HUD (`PlanPreviewRenderer`, `ErekirAssistant`)**:
  - Цветовая кодировка превью по типам блоков (бирюзовый — конвейеры, голубой — жидкости, золотой — энергия, акцентный — постройки/турели).
  - Стрелки направления потока на конвейерах/трубах, пунктирные связи между мостами и радиус действия турелей на превью.
  - Компактная панель статуса в HUD (счётчик шагов `Шаг X/Y`, активный автопилот, быстрая кнопка «Стоп стройку») и двойное пульсирующее кольцо курсора выбора.

# Erekir Assistant 2.4.0 — Единый Infrastructure Graph (P0)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Единая модель соединений (`erekirassistant.graph`)**:
  - `ConnectionType` (`ITEM`, `LIQUID`, `POWER`, `HEAT`), `NodeState` (`EXISTING`, `PLANNED`, `MISSING`).
  - `InfraNode` и `InfraEdge`: единое представление существующих и запланированных построек, их размеров, координат, поворотов и портов.
  - `InfrastructureGraph` и `InfrastructureGraphBuilder`: автоматическое построение графа связей для конвейеров, маршрутизаторов, разгрузчиков, мостов (дальность до 4 тайлов), жидкостных труб/мостов/насосов, узлов энергии (`BeamNode`/`BeamTower`) и тепловых цепочек (`ElectricHeater`, `SlagHeater`, `PhaseHeater`, `HeatRedirector`, `HeatConductor`).
- **Проверка портов и маршрутов (`InfrastructureGraphValidator`)**:
  - Выявление встречных направлений конвейеров и труб.
  - Выявление несовместимого стыка предметной и жидкостной линий.
  - Проверка дальности и соединения мостов (`duct-bridge`, `reinforced-bridge-conduit`).
  - Выявление оборванных линий без потребителя и линий без источника.
  - Интегрировано в `AssistantPlan.validationErrors()` перед подтверждением плана.
- **Юнит-тесты**: добавлен `InfrastructureGraphTest.java` (6 тестовых сценариев).

# Erekir Assistant 2.5.0 — Умная логистика (P0)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Жидкостная логистика (`LiquidThroughputPlanner`)**:
  - Защита от ошибочного смешивания разных жидкостных цепочек: во все вызовы `GridPathfinder.routeRectToRect` теперь передаются `liquid` и `plannedLiquidByTile`.
  - Учёт мостов (`reinforced-bridge-conduit`) и маршрутизаторов (`reinforced-liquid-router`) в карте запланированных жидкостей.
- **Многовходовые заводы (`MultiPortFactoryPlanner`)**:
  - Универсальный распределитель независимых портов периметра для `SiliconArcFurnace`, `CarbideCrucible`, `PhaseSynthesizer`, `SurgeCrucible`, `UnitFactory` и `UnitAssembler`.
  - Гарантированное разведение входов предметов, жидкостей, тепла и выхода продукции по разным сторонам без перекрытия.
- **Юнит-тесты**: добавлен `SmartLogisticsTest.java` (3 тестовых сценария).

# Erekir Assistant 2.6.0 — Полная производственная система (P0)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Динамический анализ рецептов (`ErekirRules.inspectRecipe`)**:
  - Извлечение `craftTime`, `outputItems`, `outputLiquids`, `heatRequirement` (`HeatCrafter`), энергопотребления и обязательных/необязательных (`!c.optional && !c.booster`) потребителей напрямую из API Mindustry.
- **Баланс производства и рекурсивные цепочки (`ProductionBalancer`)**:
  - Рекурсивное разрешение дерева производства (`surge-alloy` -> `surge-crucible` -> `silicon-arc-furnace`, `phase-fabric` -> `phase-synthesizer` -> `electrolyzer` и др.).
  - Учёт уже существующих заводов: не предлагает лишние заводы, если текущая мощность покрывает заказ.
  - Расчёт потребления/производства в секунду, времени накопления (`estimatedSecondsToAccumulate`), дефицитов компонентов и перегрузки конвейеров (> 10 предм./сек).
- **Юнит-тесты**: добавлен `ProductionBalancerTest.java` (4 тестовых сценария).

# Erekir Assistant 2.7.0 — Энергия и тепло (P0)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Power Graph и Heat Graph (`PowerHeatValidator`)**:
  - Проверка достижимости каждого запланированного энергопотребителя до реального или запланированного генератора по ортогональным лучам `BeamNode`/`BeamTower` (не считает наличие узла достаточным без связи с генератором).
  - Расчёт общего энергетического баланса сети Эрекира и предупреждение о дефиците генерации.
  - Проверка цепочек тепла (`ElectricHeater` = 3, `SlagHeater` = 8, `PhaseHeater` = 15, `OxidationChamber` = 5, `HeatRedirector`, `HeatConductor`) и достаточности подводимого тепла к потребителям (`CarbideCrucible`, `PhaseSynthesizer`, `SurgeCrucible`, `CyanogenSynthesizer`).
- **Автоисправление (`PowerHeatAutoFixer`)**:
  - Автоматический подбор маршрутов через `PowerRouter` и `HeatRouter` для изолированных потребителей с повторной проверкой графа.
- **Интеграция в `AssistantPlan.validationErrors()`** и юнит-тесты `PowerHeatGraphTest.java` (5 сценариев).

# Erekir Assistant 2.8.0 — Надёжность строительства (P0)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Восстановление планов (`PlanRecoveryManager`, `PlanExecutor`, `AssistantDialog`)**:
  - При отмене или частичном завершении плана сохраняется `lastIncompletePlan`.
  - В главном меню появляется кнопка **«Восстановить незавершённый план»**, которая строит новый план только из недостающих/разрушенных шагов без дублирования уже построенных блоков и с пересчётом графа зависимостей.
- **Каскадный пропуск зависимых шагов**:
  - При критическом сбое шага (вражеский блок, непроходимость, застревание) `PlanExecutor` вычисляет транзитивно зависимые шаги через `PlanRecoveryManager.findDependentSteps` и пропускает их вместо строительства «висячих» труб/конвейеров.
- **Юнит-тесты**: добавлен `PlanRecoveryTest.java` (3 тестовых сценария).

# Erekir Assistant 2.9.0 — Умная оборона и армия (P1)

- **Статус этапа**: ГОТОВО В КОДЕ · ТЕСТЫ ДОБАВЛЕНЫ (ожидает `gradle clean test jar` на Windows и проверки в игре).
- **Общая карта угроз (`ThreatMap`)**:
  - `routeDangerScore`: оценка опасности маршрута по пересечению зон поражения вражеских турелей.
  - `countCoveringTurrets`: подсчёт взаимного перекрытия зон турелей (для поиска пробелов и защиты буров/заводов).
  - `safeStandoffPoint`: расчёт безопасной дистанции удержания вне радиуса вражеских турелей.
- **Советник обороны и тактики (`DefenseCoverageAdvisor`)**:
  - Приоритизация неприкрытых участков вместо избыточного нагромождения 4+ турелей в одной точке.
  - Поиск наиболее уязвимых удалённых буров/заводов без прикрытия турелями.
  - Пороги отступления раненых боевых юнитов на ремонт (`shouldRetreatForRepair`).
- **Юнит-тесты**: добавлен `SmartDefenseArmyTest.java` (4 тестовых сценария).

# Erekir Assistant 2.10.0 — Единая диагностика и интерфейс (Этап 2.10.0)

## Что сделано
- **Единый диагностический движок (`erekirassistant.planning.PlanDiagnostics`)**:
  - Собирает ошибки графа зависимостей, геометрии, карты/поверхности, предметной/жидкостной логистики, энергии/тепла и стоимости ресурсов ядра.
  - Группирует проблемы по категориям (`Предметы`, `Жидкости`, `Энергия`, `Тепло`, `Геометрия`, `Карта и поверхность`, `Ресурсы ядра`, `Зависимости`).
  - Для каждой проблемы вычисляет координаты, количество зависимых шагов и конкретную подсказку по исправлению.
  - Реализовано каскадное удаление проблемного шага вместе со всеми зависимыми от него шагами (`removeStepWithDependents`) с корректным пересчётом индексов зависимостей.
- **Обновлённый экран подтверждения плана (`PlanPreviewDialog`)**:
  - Отображает сгруппированную диагностику вместо плоского списка ошибок.
  - Для каждой ошибки с координатами доступна кнопка **«Найти»** (наведение камеры на проблемную клетку с сохранением превью на карте).
  - Для ошибок на конкретном шаге доступна кнопка **«Убрать шаг»** (удаляет шаг и зависимые от него шаги, перерисовывает превью).
  - При ошибках энергии или тепла доступна кнопка **«Автоисправление сетей»** (`PowerHeatAutoFixer`), а также кнопка **«Перепроверить»**.
- **Тесты (`PlanDiagnosticsTest`)**:
  - Проверка диагностики пустого плана, группировки по категориям и каскадного удаления шагов с переиндексацией зависимостей.

# Erekir Assistant 2.11.0 — Оптимизация и производительность (Этап 2.11.0)

## Что сделано
- **Централизованный кэш (`erekirassistant.planning.PerformanceCache`)**:
  - Кэширует построение `InfrastructureGraph` (TTL 1000 мс с привязкой к поколению мира, команде, количеству зданий и хэшу шагов плана), устраняя повторные проходы по миру между `AssistantPlan.validationErrors()` и `PlanDiagnostics.analyze()`.
  - Кэширует сканирование видимых вражеских турелей (`ThreatMap.visibleEnemyTurrets`, TTL 750 мс).
  - Автоматически сбрасывается при загрузке мира (`AssistantBot` / `WorldLoadEvent`) и при нажатии **«Перепроверить»** в `PlanPreviewDialog`.
- **Кэширование валидации плана (`AssistantPlan`)**:
  - Добавлено кэширование `validationErrors()` на 500 мс с привязкой к поколению мира и количеству построек, плюс метод `invalidateValidationCache()`.
- **Разгрузка игрового цикла `Trigger.update`**:
  - `ErekirAssistant`: при паузе (`Vars.state.isPaused()`) пропускаются фоновые обновления автопилотов, тревог, трекера вражеских баз и армии.
  - `BaseCaptureTracker`: добавлен выход при паузе, пропуск команд без ядер, интервал сканирования увеличен с 45 до 90 тиков, а `Math.hypot` заменён на сравнение квадрата расстояния.
  - `AlertMonitor`: в `hasEnemyNearCore` вызов `u.dst(c)` заменён на сравнение квадрата расстояния без `sqrt`.
- **Тесты (`PerformanceCacheTest`)**:
  - Проверка TTL-кэширования сканирования турелей, сброса поколений через `invalidateAll()` и кэширования `AssistantPlan.validationErrors()`.

# Erekir Assistant 3.0.0 — Финальная интеграция (Этап 3.0.0)

## Итоги релиза 3.0.0
Завершена полная переработка мода **Erekir Assistant** (с версии `2.3.0` до `3.0.0`) строго под планету **Эрекир** (Mindustry v8, build 160.4, Java 17):

- **2.4.0 — Единый Infrastructure Graph**: общая модель узлов и соединений (`InfraNode`, `InfraEdge`, `InfrastructureGraphBuilder`, `InfrastructureGraphValidator`) для предметов, жидкостей, энергии и тепла.
- **2.5.0 — Умная логистика**: `GridPathfinder`, `DuctThroughputPlanner`, `LiquidThroughputPlanner`, независимое подключение портов многовходовых заводов (`MultiPortFactoryPlanner`).
- **2.6.0 — Полная производственная система**: динамический анализ рецептов (`ErekirRules.inspectRecipe`), рекурсивные цепочки и баланс производства (`ProductionBalancer`).
- **2.7.0 — Энергия и тепло**: `PowerHeatValidator` и `PowerHeatAutoFixer` для автоматического поиска и исправления разрывов энергосетей и тепловых сетей.
- **2.8.0 — Надёжность строительства**: `PlanRecoveryManager`, каскадный пропуск зависимых шагов в `PlanExecutor`, кнопка восстановления незавершённого плана в `AssistantDialog`.
- **2.9.0 — Умная оборона и армия**: `ThreatMap` (оценка опасности маршрутов, перекрытие турелей, безопасная точка отхода) и `DefenseCoverageAdvisor` для `DefensePlanFactory` и `ArmyCommander`.
- **2.10.0 — Единая диагностика и интерфейс**: `PlanDiagnostics` и обновлённый `PlanPreviewDialog` с группировкой проблем, переходом к клетке («Найти»), каскадным удалением шага («Убрать шаг»), автоисправлением сетей и перепроверкой.
- **2.11.0 — Оптимизация и производительность**: `PerformanceCache`, кэширование `InfrastructureGraph`, `ThreatMap` и `AssistantPlan.validationErrors()`, разгрузка `Trigger.update`.
- **3.0.0 — Финальная интеграция**: аудит отсутствия контента Серпуло и захардкоженных ключей, проверка всех внутренних импортов, сквозной интеграционный тест `ErekirIntegrationSmokeTest`.

## Проверка на Windows (Mindustry v8 build 160.4)
1. Сборка и запуск тестов:
   ```bash
   ./gradlew clean test jar
   ```
   (или `gradle clean test jar`).
2. Скопируйте `build/libs/ErekirAssistant-3.0.0.jar` в папку `mods` игры Mindustry v8 (build 160.4).
3. **Игровой smoke test на Эрекире**:
   - Загрузите любой сектор Эрекира (например, *The Onset* / *Aegis* / *Lake*), убедитесь в тосте `Erekir Assistant 3.0.0 загружен`.
   - Проверьте добычу (`PlasmaBore` + конвейер + `BeamNode`), производство с несколькими входами (`SiliconArcFurnace`), экран диагностики `PlanPreviewDialog` («Найти», «Убрать шаг», «Автоисправление сетей», «Перепроверить»), прерывание/восстановление плана и автопилот.

# Erekir Assistant 3.0.1 — Исправление многопортовых заводов (Этап 1)

## Что сделано
- **Строгое выделение и использование портов (`MultiPortFactoryPlanner`)**:
  - Координаты и направление каждого `PortSlot` теперь реально передаются в маршрутизаторы (`DuctThroughputPlanner.tapExistingItemLine` / `LiquidThroughputPlanner.routeLiquidToRect`) с изоляцией остальных периметральных клеток завода, чтобы два входа не могли занять один порт.
  - Выход продукции (`ITEM_OUT`) выделяется и проверяется отдельно от входов.
  - Добавлен строгий результат `PortAllocationResult` и `ConnectionResult` с перечнем недостающих входов (`missingInputs`) и конкретных ошибок (`errors`).
  - Если свободных портов недостаточно или хотя бы один обязательный вход (предмет или жидкость) не получил валидный маршрут, завод не считается подключённым (`connected = false`).
- **Тесты (`SmartLogisticsTest`)**:
  - Проверка заводов с 2, 3 и 4 входами.
  - Проверка ошибки при нехватке свободных портов с точным названием недостающего входа.
  - Проверка доступности порта и достижимости маршрута (`isPortAvailable`, `reachesPort`).

# Erekir Assistant 3.0.2 — Исправление Power Graph (Этап 2)

## Что сделано
- **Отказ от выдуманных значений мощности по умолчанию (`PowerHeatValidator`)**:
  - Удалены дефолты `120f`/`60f` для неизвестных генераторов и потребителей.
  - Мощность генерации (`PowerGenerator.powerProduction * 60`) и потребления (`consPower.usage * 60`) считывается напрямую из `Vars.content.block(...)`, а в headless-режиме — из точной таблицы блоков Эрекира.
  - Неизвестные блоки возвращают `Float.NaN`, попадают в `unknownPowerBlocks` и формируют предупреждение, не добавляя фиктивную энергию к балансу.
  - Добавлен раздельный учёт существующей (`existingPowerProduced`) и планируемой (`plannedPowerProduced`) генерации; при отсутствии подтверждённого источника питания план считается невалидным (`ERROR`).
- **Уточнение геометрии луча (`InfrastructureGraph.connectPowerNode`)**:
  - Учитывается размер узла (`BeamTower` 3x3) при отсчёте дальности луча от края футпринта.
  - При `Vars.world != null` луч останавливается на твёрдых препятствиях карты.
- **Тесты (`PowerHeatGraphTest`)**:
  - Проверка суммирования нескольких генераторов (существующий + планируемый), неизвестного генератора, блокировки луча препятствием и изолированных потребителей.

# Erekir Assistant 3.0.3 — Точность Infrastructure Graph (Этап 3)

## Что сделано
- **Запрет встречных мостов (`InfrastructureGraph`)**:
  - `connectBridge` не соединяет входной мост с мостом, направленным прямо в лоб (`cand.rotation == (src.rotation + 2) & 3`).
  - `connectDirectionalItem` и `connectDirectionalLiquid` учитывают встречную ориентацию мостов.
- **Усиленная валидация маршрутов (`InfrastructureGraphValidator`)**:
  - Добавлена проверка входных и выходных связей для маршрутизаторов (`ITEM_ROUTER`, `LIQUID_ROUTER`).
  - Добавлена проверка достижимости конечного потребителя (`hasDownstreamConsumer`) для исключения замкнутых циклов конвейеров/труб без цели.
  - Добавлена проверка источника жидкости (`hasUpstreamLiquidSource`).
  - Добавлены метод `reachesTarget(...)` для проверки доставки к конкретному потребителю и режим `allowIntentionalOpenEnds` для различения оборванной линии и намеренно незавершённого маршрута.
- **Тесты (`InfrastructureGraphTest`)**:
  - Покрыты все типы соединителей (конвейеры, роутеры, мосты, трубы, жидкостные роутеры и мосты, энергоузлы, тепловые блоки), встречные мосты и замкнутые циклы.

# Erekir Assistant 3.0.4 — Динамическая система рецептов (Этап 4)

## Что сделано
- **Единая модель рецептов (`ErekirRules.RecipeSpec` и `ProductionBalancer`)**:
  - `RecipeSpec` расширен раздельными списками необязательных/бустерных потребителей (`optionalItemInputs`, `optionalLiquidInputs`) и флагом `dynamicRecipe` (`ConsumeItemDynamic`).
  - `ProductionBalancer.recipeFor(...)` сначала извлекает рецепт динамически из `Vars.content.blocks()` через `ErekirRules.inspectRecipe(...)` (`fromRecipeSpec`), используя fallback-таблицу только в headless-тестах.
  - `RecipeSolver.requiredLiquidsFor` и `requiredItemsFor` переведены на `ErekirRules.inspectRecipe(...)` вместо дублирующих таблиц.
- **Циклы и дефицит жидкостей**:
  - Добавлено обнаружение циклических производственных зависимостей (`ProductionBalancer.hasCycle`, `collectRecursiveChain` и `ACTIVE_ITEM_CHAIN` в `RecipeSolver`).
  - Добавлена проверка дефицита жидкостей в `ProductionBalancer.analyze` и предупреждения при недоступности рецепта.
- **Тесты (`ProductionBalancerTest`)**:
  - Проверка всех 8 основных рецептов Эрекира, отсутствующих рецептов, дефицита жидкости и циклических зависимостей.

# Erekir Assistant 3.0.5 — Надёжность автоисправления (Этап 5)

## Что сделано
- **Надёжное автоисправление (`PowerHeatAutoFixer`)**:
  - Проверяется геометрия и занятость тайлов каждого добавленного шага (`SafeBuild.canPlace` и `occupied`).
  - Исключено добавление дублирующих блоков на одни и те же координаты и повторные попытки для уже обработанных узлов (защита от бесконечных циклов, лимит `MAX_ATTEMPTS = 3`).
  - После каждого прохода граф перестраивается и перепроверяется заново.
  - `FixResult` возвращает `success`, `fixedIssues`, `unfixedIssues` и `failureReason` — при оставшихся ошибках `success` всегда `false`.
- **Тесты (`PowerHeatAutoFixerTest`)**:
  - Проверка неудачного исправления (без мира/источника), успешного прохода на валидном плане, отклонения дублирующих/занятых клеток.

# Erekir Assistant 3.0.6 — Восстановление планов (Этап 6)

## Что сделано
- **Точная проверка и восстановление (`PlanRecoveryManager`)**:
  - Добавлен `isStepBuiltInWorld(PlanStep, Team)` для проверки уже построенных блоков по команде, координатам, типу блока, повороту и конфигурации.
  - Добавлен `StepNecessityChecker` для отсеивания шагов, которые больше не нужны после изменения карты.
  - Обязательные зависимости между оставшимися шагами сохраняются, переиндексируются и проверяются через `PlanGraphValidator`.
  - При восстановлении пересчитываются стоимость оставшихся шагов (`PlanCost.estimate`) и корректность маршрутов/сетей (`InfrastructureGraphValidator`, `PowerHeatValidator`), а при нехватке ресурсов или битых зависимостях план переводится в `BLOCKED`.
- **Тесты (`PlanRecoveryTest`)**:
  - Проверка прерванного строительства, частичного разрушения инфраструктуры, фильтрации ненужных шагов и блокировки при нехватке ресурсов.

# Erekir Assistant 3.0.7 — Исправление кэширования (Этап 7)

## Что сделано
- **Точная инвалидация (`PerformanceCache`)**:
  - Заменена проверка только количества зданий на полный структурный отпечаток мира (`worldFingerprint`), учитывающий координаты, тип блока, поворот и конфигурацию построек.
  - В `computeStepsHash` добавлен учёт `config` каждого планируемого шага (вместе с координатами, типом блока и поворотом).
  - Добавлена подписка на события Mindustry (`BlockBuildEndEvent`, `BlockDestroyEvent`, `BuildRotateEvent`, `ConfigEvent`, `WorldLoadEvent`) через `PerformanceCache.registerWorldListeners()`, подключённая в `ErekirAssistant.java`.
- **Тесты (`PerformanceCacheTest`)**:
  - Проверка инвалидации при повороте, изменении конфигурации, добавлении шагов и `invalidateInfrastructure()`.
  - Замер скорости построения большого графа (1600 узлов).

# Erekir Assistant 3.0.8 — Документация (Этап 8)

## Что сделано
- Обновлён `README.md` до актуального состояния 3.1.0 с таблицей подсистем и честными статусами.
- Полностью обновлён `PROJECT_HANDOFF.txt` (структура пакетов, точки входа, статусы).
- Синхронизированы статусы этапов в `TZ_3.0.0.md` и `TZ_3.1.0.md` с чётким разделением:
  - `[x] ГОТОВО В КОДЕ`
  - `[x] ТЕСТЫ ДОБАВЛЕНЫ`
  - `[ ] ТЕСТЫ ПРОЙДЕНЫ`
  - `[ ] ПРОВЕРЕНО В ИГРЕ`

# Erekir Assistant 3.1.0 — Интеграционная стабилизация (Этап 9)

## Итоги цикла стабилизации 3.0.1–3.1.0
- **3.0.1 (Многопортовые заводы)**: `MultiPortFactoryPlanner` — передача координат и направления `PortSlot` в маршрутизаторы, раздельная проверка входов и выхода, возврат точного имени недостающего входа.
- **3.0.2 (Power Graph)**: `PowerHeatValidator` и `InfrastructureGraph` — чтение мощности из `Vars.content.block(...)`, удаление выдуманных дефолтов `120f`/`60f`, разделение неизвестных и нулевых значений, учёт размера `BeamTower` и препятствий на пути луча.
- **3.0.3 (Infrastructure Graph)**: `InfrastructureGraph` и `InfrastructureGraphValidator` — запрет встречных мостов, проверка входа/выхода роутеров, достижимость потребителя и источника жидкости, различение оборванных и незавершённых маршрутов.
- **3.0.4 (Динамическая система рецептов)**: `ErekirRules`, `ProductionBalancer`, `RecipeSolver` — единая модель `RecipeSpec`, проверка опциональных vs обязательных потребителей, защита от циклов, проверка дефицита жидкостей.
- **3.0.5 (Автоисправление)**: `PowerHeatAutoFixer` — проверка геометрии/занятости, запрет дублей, лимит `MAX_ATTEMPTS = 3`, раздельный возврат `fixedIssues` и `unfixedIssues`.
- **3.0.6 (Восстановление планов)**: `PlanRecoveryManager` — проверка построенного по команде/координатам/повороту/конфигурации, фильтрация ненужных шагов, пересчёт стоимости и перепроверка графа/маршрутов.
- **3.0.7 (Кэширование)**: `PerformanceCache` — структурный отпечаток мира (`worldFingerprint`), подписка на события Mindustry, учёт `config` в шагах.
- **3.0.8 (Документация)**: обновлены `README.md`, `PROJECT_HANDOFF.txt`, синхронизированы `TZ_3.0.0.md` и `TZ_3.1.0.md`.
- **3.1.0 (Интеграционная стабилизация)**: исправлены ошибки сигнатур в тестах (`PlanDiagnosticsTest`, `SmartLogisticsTest`, `PlanRecoveryTest`, `ErekirIntegrationSmokeTest`), добавлены сквозные smoke-тесты всех подсистем.

## Статус (по правилам ТЗ)
- `[x] ГОТОВО В КОДЕ`
- `[x] ТЕСТЫ ДОБАВЛЕНЫ`
- `[ ] ТЕСТЫ ПРОЙДЕНЫ` (выполните `gradle clean test jar` на машине с JDK 17)
- `[ ] ПРОВЕРЕНО В ИГРЕ` (выполните игровой smoke test на Mindustry v8 build 160.4)

# Erekir Assistant 3.2.0 — Changelog

**Базовая версия:** 3.1.0  
**Целевая игра:** Mindustry v8 build 160.4 (строго Эрекир, Java 17)

## Что сделано в 3.2.0 (P0 — Стабилизация строительства и производства)

1. **Транзакционный `RecipeSolver` (`production/RecipeSolver.java`)**:
   - Добавлен откат транзакции при отсутствии питания (`PowerRouter` + `PowerAuditor.needsLocalPower`), тепла, жидкостей, обязательных предметов или маршрута вывода продукции (`GridPathfinder.routeRectToRect`).
   - `ensureIngredients`, `ensureFluidChain` и `ensureItem` возвращают `boolean` и откатывают промежуточные шаги при провале любого звена (включая цепочку `surgeAlloy -> silicon`).
2. **Исправление `HeatRouter` (`logistics/HeatRouter.java`)**:
   - Для `phaseHeater` и `electricHeater` сначала проверяется/прокладывается питание (`PowerRouter.routePowerToRect` / `PowerAuditor.needsLocalPower`), и только при подтверждённом питании шаг фиксируется в плане и добавляет тепло в расчёт.
3. **Типизированная политика замены построек (`ReplacePolicy` и `SafeBuild`)**:
   - Введены `ReplacePolicy` (`NONE`, `REPLACE_OWN_DUCT`, `REPLACE_OWN_CONDUIT`, `UPGRADE_OWN_DRILL`, `RECLAIM_DERELICT`, `CAPTURE_ALLOWED_TARGET`) и поле `expectedOriginalBlock` в `PlanStep`.
   - `SafeBuild.isReplacementAllowed(...)` проверяет и политику замены, и неизменность исходного блока на тайле.
   - `DuctThroughputPlanner`, `LiquidThroughputPlanner`, `BaseCapturePlanFactory`, `MiningPlanFactory`, `InfrastructureValidator` и `PlanExecutor` переведены с `SafeBuild.REPLACE_MARK` на `ReplacePolicy`.
4. **Машина состояний шагов (`StepState`) и строгий DAG в `PlanExecutor` (`planning/PlanExecutor.java`)**:
   - Добавлен `StepState` (`PENDING`, `QUEUED`, `BUILDING`, `BUILT`, `DEFERRED`, `FAILED`, `CANCELLED`).
   - `deferStepNear` ограничивает перенос шага через `clampDeferIndexForDag`, не позволяя перенести шаг позже его зависимых.
   - `queueNearbyLookahead` проверяет `canQueueLookaheadStep` и политику замены перед постановкой в очередь `unit.addBuild(...)`.
5. **Обязательная проверка модулей Т5 (`units/UnitProductionPlanFactory.java`)**:
   - При нехватке места под `basicAssemblerModule` план получает статус `PlanStatus.BLOCKED`.
   - При успешном размещении модуля добавляется зависимость `DependencyType.PAYLOAD` (`MODULE -> ASSEMBLER`).
6. **Независимые энергосети и проверка генераторов (`logistics/PowerAuditor.java`)**:
   - `needsMorePower` проверяет каждый `PowerGraph` раздельно через `hasDeficitAcrossGraphs` вместо суммирования разных сетей.
   - `needsLocalPower` учитывает наличие линии питания и подводящих труб для планируемых топливных генераторов и реакторов.
7. **Учёт конфигурации фабрик в `AutopilotController` (`autopilot/AutopilotController.java`)**:
   - В `runPhase5EndgameT3ToT5` добавлена проверка `hasConfiguredFactoryForUnit` по конфигурации/рецепту фабрики вместо простого `getCount(...) == 0`.

## Статус проверки
- `[x] ГОТОВО В КОДЕ`
- `[x] ТЕСТЫ ДОБАВЛЕНЫ` (`src/test/java/erekirassistant/planning/Stabilization320Test.java`, обновлены `InfrastructureValidatorTest.java`)
- `[ ] ТЕСТЫ ПРОЙДЕНЫ` (в sandbox-среде отсутствуют `gradle`, `javac` и `Mindustry-v160.4.jar`)
- `[ ] ПРОВЕРЕНО В ИГРЕ`

# Erekir Assistant 3.3.0 — Changelog

**Базовая версия:** 3.2.0  
**Целевая игра:** Mindustry v8 build 160.4 (строго Эрекир, Java 17)

## Что сделано в 3.3.0 (P1 — Реальная инфраструктурная модель)

1. **Полноценный `PayloadNetworkGraph` (`graph/PayloadNetworkGraph.java`)**:
   - Добавлен направленный граф payload-логистики (`PRODUCER`, `CONVEYOR`, `ROUTER`, `LOADER`, `UNLOADER`, `CONSTRUCTOR`, `ASSEMBLER`, `MASS_DRIVER`).
   - Проверяется согласование сторон, размеров (`maxPayloadSize`), встречных конвейеров и достижимость целей (`reachesTarget`, `validate`).
2. **Интеграция `MultiPortFactoryPlanner` и прокладка выхода продукции**:
   - В `MultiPortFactoryPlanner` добавлен `routeFactoryOutput(...)` для прокладки вывода продукции из выделенного `PortKind.ITEM_OUT`.
   - `RecipeSolver.tryAddProducer` и `MiningPlanFactory.createCraftedPlan` выделяют порты через `MultiPortFactoryPlanner.allocatePortsStrict(...)` и маршрутизируют каждый вход и выход к своему `PortSlot`.
3. **Интеграция `ProductionBalancer` в планирование производства**:
   - `MiningPlanFactory.createCraftedPlan` вызывает `ProductionBalancer.calculateBalance(...)` для учёта баланса, энергопотребления, тепла и предупреждений по ресурсам.
   - В `RecipeSolver` добавлен `planBalancedChain(...)`.
4. **Исправление A* в `GridPathfinder` (`logistics/GridPathfinder.java`)**:
   - Введены `TransportMode`, `BridgeState` и `PathState(x, y, direction, transportMode, bridgeState)` в качестве ключа `bestG`, чтобы пути с разным направлением или состоянием моста не затирали друг друга.
5. **Проверка выходов заводов и пропускная способность рёбер графа**:
   - В `InfraEdge` добавлено поле `throughputPerSec`, в `InfrastructureGraph` — `edgeCapacity(...)` (10/с для `duct`, 20/с для `surge-conveyor`, 100/с для труб).
   - В `InfrastructureGraphValidator` добавлены `validateFactoryOutputs(...)` и расчёт узкого места `bottleneckThroughput(...)`.
6. **Единый путь создания `NeoplasiaReactor`**:
   - В `PowerAuditor` выделен единый метод `planNeoplasiaReactor(...)` с обязательным отводом неоплазмы (`>= 3` тайлов `reinforcedConduit`), аркицитом, водой и питанием; `RecipeSolver.ensureFluidChain(Liquids.neoplasm, ...)` переведён на него же.

## Статус проверки
- `[x] ГОТОВО В КОДЕ`
- `[x] ТЕСТЫ ДОБАВЛЕНЫ` (`src/test/java/erekirassistant/graph/Infrastructure330Test.java`)
- `[ ] ТЕСТЫ ПРОЙДЕНЫ` (в sandbox-среде отсутствуют `gradle`, `javac` и `Mindustry-v160.4.jar`)
- `[ ] ПРОВЕРЕНО В ИГРЕ`

# Erekir Assistant 3.4.0 — Changelog

**Базовая версия:** 3.3.0  
**Целевая игра:** Mindustry v8 build 160.4 (строго Эрекир, Java 17)

## Что сделано в 3.4.0 (P1/P2 — Автоматизация, Gemini и надёжность UI)

1. **Единый `AutomationCoordinator` (`automation/AutomationCoordinator.java`, `ErekirAssistant.java`)**:
   - Введён единый владелец автоматизации (`Mode.NONE`, `JAVA_AUTOPILOT`, `GEMINI_AUTOPILOT`), исключающий одновременную работу Java-автопилота и Gemini-автопилота.
   - При переключении или сбросе автоматически отключается второй контроллер и отменяются незавершённые HTTP-запросы.
2. **Безопасное подтверждение Gemini-приказов (`ui/GeminiCommandDialog.java`, `ui/PlanPreviewDialog.java`, `ai/GeminiAutopilotController.java`)**:
   - `GeminiPlanDispatcher.applyArmyOrder(...)` в диалоге команд вызывается только после нажатия игроком «Подтвердить» при `plan.canExecute() == true`.
   - `GeminiAutopilotController` использует `plan.canExecute()` перед запуском.
3. **Защита API-ключа, выбор модели и отмена HTTP-запросов (`ai/GeminiConfig.java`, `ai/GeminiClient.java`, `ui/GeminiCommandDialog.java`)**:
   - Выбор модели строго ограничен белым списком `AVAILABLE_MODELS` через `sanitizeModel(...)`.
   - Ключ передаётся в заголовке `x-goog-api-key` вместо URL-параметра `?key=`, а в UI поле ввода скрывается (`setPasswordMode(true)`) и отображается через `maskApiKey(...)`.
   - `GeminiClient.sendAsync` поддерживает `cancelPendingRequests()` с поколением запросов при сбросе/переключении.
4. **Расширенный `AlertMonitor` (`alerts/AlertMonitor.java`)**:
   - Добавлены проверки: остановленные заводы (`efficiency <= 0.01f`), дефицит тепла (`HeatConsumer`), разрыв энергосетей (обесточенные потребители) и потеря буров (`lastDrillCount`).
5. **`PlanExecutionReport` и постпроверка комплексов (`planning/PlanExecutionReport.java`, `planning/PlanExecutor.java`)**:
   - Добавлен структурированный `PlanExecutionReport` с учётом готовых буров и заводов (`verifiedFactories`/`readyFactories`, `verifiedDrills`/`readyDrills`).
   - `verifyAndHealPlan` в `PlanExecutor` расширен на заводы и фабрики юнитов (`GenericCrafter`, `UnitFactory`, `Reconstructor`, `UnitAssembler`).
6. **UI-диагностика `FixResult` и отрисовка `BridgeLink` (`ui/PlanPreviewDialog.java`, `planning/PlanPreviewRenderer.java`)**:
   - В `PlanPreviewDialog` отображаются `FixResult.success()`, количество исправленных проблем `fixedIssues`, `failureReason` и список `unfixedIssues`.
   - В `PlanPreviewRenderer` добавлен расчёт и отрисовка направленных связей мостов `BridgeLink` (с выделением встречных/некорректных мостов).
7. **Сквозные тесты (`src/test/java/erekirassistant/EndToEnd340Test.java`)**:
   - Добавлены тесты на `AutomationCoordinator`, `GeminiConfig`, `AlertMonitor`, `BridgeLink`, `InfrastructureGraph` + `PayloadNetworkGraph` + `ProductionBalancer` + `PlanExecutionReport`.

## Статус проверки
- `[x] ГОТОВО В КОДЕ`
- `[x] ТЕСТЫ ДОБАВЛЕНЫ` (`src/test/java/erekirassistant/EndToEnd340Test.java`)
- `[ ] ТЕСТЫ ПРОЙДЕНЫ` (в sandbox-среде отсутствуют `gradle`, `javac` и `Mindustry-v160.4.jar`)
- `[ ] ПРОВЕРЕНО В ИГРЕ`

## Пост-аудитные исправления (P0 / P1 / P2)
- **Сборка и API Mindustry v8 (Erekir)**:
  - `AlertMonitor`: исправлен расчёт тепла через `sideHeat()`, добавлен учёт `b.enabled`, исправлено обновление `lastDrillCount` и вызов `evaluateHealthSnapshot(...)` в `update()`.
  - `ErekirRules`: исправлен импорт `mindustry.world.blocks.production.HeatCrafter`.
  - `InfrastructureGraphBuilder` и `InfrastructureGraph`: убран несуществующий `Blocks.heatConductor`, разделены теплоблоки Эрекира, добавлена передача тепла для `FACTORY` и фильтрация входящих транспортных узлов в `connectPerimeterOutputs`.
  - `GridPathfinder`, `ProductionBalancer`, `PlanExecutionReport`: исправлены сигнатуры `Node(...)`, `calculateBalance(...)` и `PlanExecutionOutcome.SUCCEEDED`.
  - `UnitProductionPlanFactory` и `PayloadNetworkGraph`: заменены все Serpulo-блоки `payload-conveyor`/`payload-router` на Erekir `reinforced-payload-conveyor`/`reinforced-payload-router`, разделены `PRODUCER`/`REFABRICATOR`/`ASSEMBLER`, исправлена ориентация модуля T5 по `Geometry.d4(rot)`, последовательные payload-зависимости и подключена валидация `PayloadNetworkGraph`.
- **Автоматизация, Gemini и UI**:
  - `ErekirAssistant`, `AssistantDialog`, `GeminiCommandDialog`: оба режима автопилота и HUD-статус подключены к `AutomationCoordinator`.
  - `GeminiClient` и `GeminiAutopilotController`: гарантированный сброс `requestInFlight` и `busy` при отмене запроса, проверка `isPaused()` в `onSuccess`, защита от перезаписи ключа и подтверждение приказа армии при `IDLE`.
  - `PlanPreviewDialog` и `PlanPreviewRenderer`: сохранение `onConfirm` при выходе на карту и в альтернативах, пересчёт `PlanCost` и `PlanStatus` после `PowerHeatAutoFixer`, удалена дублирующаяся отрисовка мостов.
- **Планирование и логистика**:
  - `PlanExecutor`: `ReplacePolicy.REPLACE_OWN_CONDUIT` для кондуитов при обходе, пропуск `markDependentsSkipped` при успешной вставке обхода, дедупликация отложенных шагов при аудите.
  - `RecipeSolver`: транзакционная `ensureIngredients(...)`, правильный порядок `Items.silicon` -> `surgeCrucible`, вызов `evaluateProducerTransaction`.
  - `HeatRouter`, `MultiPortFactoryPlanner`, `PowerAuditor`, `SafeBuild`, `InfrastructureGraphValidator`: исправлены проверки нагревателей без `electricHeater`, резервация выходного порта, дедупликация кандидатов периметра, строгий `reachesPort`, учёт всех жидких входов генераторов, защита тумана/SafeBuild в дренаже неоплазмы, расширен выход `UnitAssembler` и поддержка `surge-conveyor`/`surge-router` в `REPLACE_OWN_DUCT`.
- **Тесты**: исправлены `EndToEnd340Test`, `Infrastructure330Test`, `PlanDependencyIntegrationTest`, добавлены новые unit-тесты (всего 39 тестовых файлов, 153 `@Test` метода).

### Дополнительные исправления по итогам второго 3-агентного аудита
- `UnitProductionPlanFactory`: устранено затенение параметра `rot` в `tryPlaceAssemblerModule` (ошибка компиляции P0), добавлена блокировка плана при провале `RecipeSolver` или `PayloadNetworkGraph.validate()`, исправлен поиск источника в `wireStageItemInputs` (исключены входные буферы крафтеров).
- `HeatRouter` и `PowerAuditor`: убрано двойное добавление шагов в `routeHeatToRect`, исправлена константа тепла `atmospheric-concentrator` (`24f`), заменены прямые вызовы `Build.validPlace` на `SafeBuild.canPlace`, улучшена проверка подключённых нагревателей и суммарного локального энергобаланса с откатом `occupied`.
- `RecipeSolver` и `MultiPortFactoryPlanner`: исправлен повторный учёт `siliconArcFurnace` для цепочки `surgeAlloy`, добавлен транзакционный откат `DuctThroughputPlanner` и `LiquidThroughputPlanner` через `Snapshot/Restore`.
- `PlanExecutor`: удалён дубль отложенного шага из `executionQueue`, добавлена обработка проваленных зависимостей без deadlock, очистка `cascadeSkippedSteps`/`lastReport` в `cancel()`.
- `GeminiClient`, `GeminiAutopilotController`, `GeminiCommandDialog`, `PlanPreviewDialog`, `SchematicsDialog`: предотвращены ложные тосты при штатной отмене, закрытие `GeminiCommandDialog` отменяет активный запрос, добавлена блокировка кнопок во время `busy`, пересчёт `PlanCost`/`PlanStatus` при удалении шага.
- `ProductionBalancer`, `DefensePlanFactory`, `InfrastructureGraph`, `InfrastructureGraphValidator`, `PayloadNetworkGraph`: фильтрация рецептов по планете Эрекир, исправлена `pickErekirDoor()` (`blast-door`), многососеднее подключение тепла и строгий upstream-поиск источников.

# Erekir Assistant 3.5.0 — Changelog

## Исправления компиляции и API (Mindustry v8 build 160.4 / Arc)
- `PowerAuditor`: добавлен импорт `SafeBuild`, вызов `PowerRouter.hasPowerCoverageNear` заменён на `PowerRouter.isNearExistingPower`.
- `InfrastructureGraph`: добавлены импорты `java.util.Set` и `java.util.HashSet`.
- `PlanRecoveryManager`: вызов `PlanCost.estimate` заменён на `PlanCost.calculate`.
- `MiningPlanFactory`: добавлен helper `footprintOverlaps` в `createUpgradePlan`.
- `GeminiClient`: исправлена работа с `Jval` (`candidates.asArray().size`, `parts.asArray().size`, пропуск `thought: true` частей, проверка `finishReason`).
- `ReconPlanFactory`: устранено повторное объявление `occupied` и добавлено объявление `steps` в `planFrontierRadar`.
- `SectorSnapshotBuilder`: исправлен вызов сканера рудных залежей (`DepositScanner.scan(terrain)`).
- `AutopilotController`: исправлена проверка активного плана фабрики юнитов (`UnitFactoryBuild.currentPlan`).
- `PlanPreviewDialog`: исправлен вызов `PlanDiagnostics.analyze` и пересчёт статуса плана.
- `PlanRecoveryTest`: добавлен тестовый фабричный метод `PlanCost.unaffordableEmpty()`.
- Удалены все неиспользуемые импорты в основном коде и тестах (`0` лишних импортов).

## Планирование, логистика и исполнение планов
- `PlanExecutor`: при успешном обходе препятствия (`tryRerouteAroundBlockedStep`) шаг больше не помечается как `FAILED` до попытки обхода, что предотвращает каскадную отмену зависимых шагов; добавлена защита от бесконечного цикла откладывания по зависимостям (`MAX_DEFER_RETRIES`), проверка `unit.type != null`, проверка смежности `prev`/`next` при обходе, защита `SafeBuild.protectedTiles` в `verifyAndHealPlan` и безопасность lookahead.
- `MiningPlanFactory`: в `createCraftedPlan` и `planIndustryCluster` добавлены обязательные проверки подключения тепла (`HeatRouter.routeHeatToRect`) и энергии, статус `BLOCKED` при сбое инфраструктуры, построение графа зависимостей (`PlanDependency`) для кластера и транзакционный откат (`LiquidThroughputPlanner.snapshot`/`restore`) в `wireInputToFactory`.
- `RecipeSolver`: добавлен транзакционный откат занятых клеток и шагов при сбое прокладки трубы неоплазмы от `NeoplasiaReactor`, а также локальный резерв `PowerAuditor.planPowerSource` при отсутствии сети.
- `HeatRouter`: унифицирована тепловая потребность `atmospheric-concentrator` (`24f`), а локальное питание нагревателей проверяется через `PowerRouter.isNearExistingPower`.
- `PowerAuditor`, `LiquidThroughputPlanner`, `DuctThroughputPlanner`, `MultiPortFactoryPlanner`, `GridPathfinder`, `PowerFarmPlanFactory`, `DrillSelector`: усилены транзакционные откаты, проверка `SafeBuild.canPlace` / `isReplacementAllowed`, проверка подключения энергосети и конфликтов на целевых клетках.

## Юниты, графы инфраструктуры и безопасность
- `PayloadNetworkGraph`: исправлен ложный блок T2/T3 цепочек юнитов (`Kind.REFABRICATOR` больше не требует обязательного исходящего payload-узла при спавне юнита на карту), исправлен размер `prime-refabricator` (`5×5`) и фильтрация входящих рёбер в `ROUTER`.
- `UnitProductionPlanFactory`: проброс `blockedByInfra` при сбое сборочных модулей цеха, замена `Build.validPlace` на `SafeBuild.canPlace`, корректное питание альтернативного плана цепочки фабрик.
- `InfrastructureGraph`, `InfrastructureGraphBuilder`, `PowerHeatValidator`, `InfrastructureGraphValidator`: 3-сторонняя маршрутизация тепла через `heat-router`, учёт теплоотдачи `neoplasia-reactor`, расчёт выработки `ThermalGenerator` с учётом `size * size`, дедупликация узлов `world:`/`step:`, проверка источника за `ITEM_UNLOADER`.
- `SafeBuild`: усилены `CAPTURE_ALLOWED_TARGET`, `blockedByExisting` (проверка команды и координат `ConstructBuild`) и защитная зона выхода `UnitAssembler.areaSize`.
- `DefensePlanFactory`, `MiningThreatAdvisor`, `RepairPlanFactory`, `SchematicPlanFactory`: добавлены null-проверки `team.data()`, проверка озона для `sublimate`, боковые стены коридора 2×2, `SafeBuild.canPlace` и проверка тумана войны по всему контуру схемы.

## Автоматизация, Gemini ИИ, алерты и UI
- `GeminiAutopilotController`, `AutopilotController`, `AlertMonitor`, `PlanPreviewRenderer`, `PlanPreviewDialog`, `SchematicsDialog`, `ErekirAssistant`: предотвращение перезаписи ручного плана коллбэком Gemini, корректный учёт простаивающих `UnitFactoryBuild`/`ReconstructorBuild`, очистка коллбэка в `setPreviewPlan(plan)`, блокировка повторного запроса каталога схем, удаление дублирующей кнопки закрытия в превью.

## Тесты
- Добавлены и обновлены модульные тесты (`43` тестовых файла, `166` `@Test` методов): `GeminiClientTest`, `AlertMonitorTest`, `PlanPreviewRendererTest`, `EndToEnd350Test`, исправлен `PlanRecoveryTest`.

# Erekir Assistant 3.5.1 – 3.5.9 — Changelog

## 3.5.9
- `ErekirAssistant`: исправлена ошибка компиляции в `selectionLabel(SelectionMode)` — добавлена обработка `SelectionMode.SAND`.
- `CHANGELOG_3.5.9.md`: добавлен сводный changelog всех изменений с 3.5.1 по 3.5.9.

## 3.5.8
- `AssistantBot`: при включённом эскорте (`armyCommander.isEscortMode()`) бот отцепляется от игрока и сам ведёт отряд в сторону врага с темпом, согласованным со скоростью отстающих юнитов (`escortMaxMoveSpeed`).
- `ArmyCommander`:
  - добавлен поиск направления на врага (`findEnemyTargetWorld`) с приоритетом видимых угроз и резервным ориентиром на вражеские ядра/спавны при тумане войны;
  - добавлен выбор маршрута обхода турелей (`chooseTacticalApproachPoint`) с оценкой опасности пути, перекрытия турелей и проходимости тайлов;
  - добавлен автоподбор построения (`chooseEscortFormation`) в зависимости от состава отряда и обстановки (`SIEGE_KITE`, `FLANK_ENVELOPMENT`, `WEDGE_BREACH`, `PATROL_INTERCEPT`, `LINE_PHALANX`).
- `ArmyCommandDialog`: обновлён тост запуска эскорта.

## 3.5.7
- `ArmyCommander`:
  - добавлен фокус-огонь и выбор приоритетной цели через `TargetScorer.findBestTarget` + `commandTarget`;
  - добавлено отступление раненых юнитов (< 25% HP) к безопасному `RegenProjector` и возврат в строй после восстановления (>= 70% HP);
  - добавлен кайтинг за радиусом вражеских турелей (`adjustGoalOutsideTurrets`) для `SIEGE_KITE`, `AIR_SIEGE` и дальнобойных `MECH_SUPPORT`;
  - порог перевыдачи команды движения увеличен с `8f` до `24f`, разворот строя обновляется при смещении угрозы > `48f`, добавлено авто-подкрепление свободных юнитов в `PATROL_INTERCEPT`, `escortMode` и автопилоте.

## 3.5.6
- `DuctThroughputPlanner`, `MiningPlanFactory`:
  - предотвращены лобовые столкновения конвейеров и боковое слияние в `ArmoredDuct`;
  - исправлено продолжение сборной магистрали от `(sx, sy, rot)` и проброс `allowLiveMerge` в `tryBuildCollectorBus`;
  - добавлен резервный вывод к союзным конвейерам того же ресурса при перегруженном периметре ядра;
  - перед выбором крупных буров (`largePlasmaBore`, `largeCliffCrusher`) проверяется доступность воды/пара для водорода;
  - при автодобыче снижен приоритет ресурсов, у которых хранилище ядра уже заполнено.

## 3.5.4 – 3.5.5
- `BaseCapturePlanFactory`, `BaseCaptureDialog`: добавлено поэтапное восстановление захваченной базы врага (`CORE_AND_POWER`, `MINING_AND_LOGISTICS`, `PRODUCTION_AND_UNITS`, `DEFENSE_TURRETS`, `WALLS_AND_OTHER`, `ALL_STAGES`).
- `PlanPreviewDialog`, `PlanExecutor`: добавлена кнопка принудительного запуска плана «Выполнить в любом случае» (`startForced`) даже при наличии предупреждений диагностики.

## 3.5.3
- `ConnectPlanFactory`: восстановлено подключение `Constructor` — прямое чтение `ConstructorBuild.recipe.requirements`, поиск производителей в радиусе 120 тайлов, запись маршрута, резервный забор из слабонаполненных линий (`0.1f`) и явные предупреждения об отсутствующих источниках.

## 3.5.2
- `MiningPlanFactory`, `OreDeposit`, `MiningSetupDialog`, `AssistantDialog`: добавлен режим «Указать песок на карте (поровну к печкам)», локализация расстояния/упаковки на длинных песчаных стенах (`OreDeposit.minDistanceTo`, `nearTarget`) и балансировщик на `DuctRouter` для равномерного распределения песка между 2–8 печками.
- `LiquidRouter`, `LiquidThroughputPlanner`: приоритет свободных/неиспользуемых источников воды (`ventCondenser`, `reinforcedPump`) при подключении наземных буров и корректное боковое ответвление трубопроводов.

## 3.5.1
- `GridPathfinder`: исправлена видимость метода `directionBetween` (`private` -> `public`) для `MiningPlanFactory`.

# Erekir Assistant 3.5.10 — Changelog

- `BotToast`: добавлена централизованная очередь уведомлений с дедупликацией и последовательным показом, исключающая наложение тостов от бота и `AlertMonitor`.
- `AssistantBot` и `sprites/erekir-assistant.png`:
  - переработан внешний вид и параметры `UnitType` бота под стиль юнитов Эрекира (угловатая графитовая броня, янтарные акценты ядра, `Pal.darkOutline`, парные боковые двигатели `UnitEngine`, шлейф и подсветка);
  - добавлен пассивный добывающий луч: если игрок вручную добывает ресурс (бериллий, графит и др.), бот синхронизирует скорость/уровень добычи с юнитом игрока, наводится на ближайший подходящий тайл руды и сразу отправляет добытые ресурсы в ядро.
- `CHANGELOG.md` и `TZ.md`: все разрозненные файлы `CHANGELOG_*.md` и `TZ_*.md` объединены в хронологическом порядке с отметками выполнения.

# Erekir Assistant 3.5.11 — Changelog

- `AssistantBot`: удалено несуществующее в `UnitType` (Mindustry v8 build 160.4) поле `trailWidth`, исправлена ошибка компиляции.

# Erekir Assistant 3.5.12 — Changelog

- `DuctThroughputPlanner`: глобально переработан поиск и врезка в существующие линии материалов:
  - `collectLiveDuctsCarryingItem` теперь обходит всю сеть (`duct`, `armoredDuct`, `ductRouter`, `overflowDuct`, `underflowDuct`) и распознаёт буры/заводы (`GenericCrafter.outputItems`, `BeamDrill`, `Drill`, `WallCrafter`), включая временно пустые сегменты линии;
  - `tapExistingItemLine` перебирает до 12 лучших кандидатов (вместо 1), умеет ответвляться от уже стоящих `ductRouter`/`overflowDuct`/`underflowDuct` без лишней замены и расширил радиус поиска до `360` тайлов.
- `ConnectPlanFactory`:
  - при подключении `Constructor` передняя клетка выхода payload защищается от перекрытия входными конвейерами;
  - добавлена фиксация `occupied` для маршрутов от производителей при многокомпонентных рецептах;
  - `routeItemFromNearestProducer` расширен до `320` тайлов с перебором до 10 ближайших производителей (включая `BeamDrill`, `Drill`, `WallCrafter` и `outputItems`);
  - `hasAdjacentInputFor` проверяет только блоки, реально направленные в целевой блок.

# Erekir Assistant 3.5.13 — Changelog

- `ArmyCommander` и `AssistantBot`: исправлен эскорт бота на картах со шлаком, реками и узкими перешейками:
  - при наличии наземных юнитов бот больше не летит напрямую через шлак/стены, а прокладывает проходимый наземный маршрут через `GridPathfinder.findGridPath` с учётом зон вражеских турелей (`computeGroundAwareWaypoint`);
  - якорь строя привязывается к проходимой суше (`clampAnchorToPassableGround`, радиус поиска свободного тайла увеличен до `20–24` тайлов), чтобы слоты формации не ставились посреди шлакового озера;
  - центр отряда считается по медиане координат (чтобы разделённый отряд не давал точку в центре пропасти), а при отставании юнитов (`avgDist > 150f` или `maxDist > 260f`) бот останавливается и подтягивается к отряду.

# Erekir Assistant 3.5.14 — Changelog

- `ArmyCommander`: доработан эскорт для парящих кораблей (`Elude` / `hovering = true`) и смешанных отрядов:
  - для отрядов из парящих кораблей шлак/жидкость считаются проходимыми (обходятся только твёрдые стены и турели);
  - скорость бота при эскорте ограничена `0.85x` от скорости самого медленного юнита отряда (`minSpeed`), чтобы бот физически не мог улететь вперёд;
  - при бое (`attackTarget != null`) или отставании юнитов (`avgDist > 115f` / `maxDist > 210f`) бот останавливается и ждёт перед строем;
  - порог перевыдачи `commandPosition` в эскорте увеличен до `48f` для исключения дёрганья `CommandAI`.

# Erekir Assistant 3.5.15 — Changelog

- `ErekirAssistant` (HUD в левом нижнем углу): добавлена кнопка **«Бот-командир: ВКЛ/ВЫКЛ»** над стандартной панелью командования армией.
- `ArmyCommander` и `ArmyPreviewRenderer`: при включённом режиме «Бот-командир» правый клик (`ПКМ`) по карте задаёт точку назначения (`commandDirectTo`), куда бот ведёт отряд в строю с обходом препятствий, турелей и контролем скорости; цель и маршрут отображаются зелёным маркером на карте.

# Erekir Assistant 3.5.16 — Changelog

- `BaseCaptureTracker`: радиус сканирования вражеских баз расширен с `44` до `72` тайлов, а период обновления сокращён с `90` до `45` тиков для полного захвата крупных баз и внешнего периметра турелей.
- `BaseCapturePlanFactory`:
  - добавлено автоматическое подключение восстановленного ядра к ближайшей союзной энергосети через `PowerRouter.routePowerToRect`;
  - добавлены зависимости питания (`PlanDependency`) от генераторов/узлов к турелям, заводам и бурам;
  - в этап `CORE_AND_POWER` включены нагреватели, насосы и топливные заводы вблизи генераторов, чтобы энергетика запускалась сразу;
  - `RegenProjector` у турелей отнесён к обороне, а `PayloadConveyor`/`PayloadRouter`/`PayloadLoader` выстроены до `Reconstructor` и `UnitAssembler`.
- `BaseCaptureDialog`: первый непустой этап автоматически подсвечивается как рекомендуемый (`►`).

# Erekir Assistant 3.5.17 — Changelog

- `ErekirAssistant`: исправлена сигнатура `armyHud.button` под Arc UI (`Cons<Button>` с динамическим `btn.label(...)`).

# Erekir Assistant 3.5.18 — Changelog

- `PlanExecutor` и `ErekirAssistant` (HUD): добавлена кнопка **«Пропустить блок»** (`skipCurrentStep()`) и отображение текущего строящегося блока (с красной подсветкой при застревании), позволяющие отменить проблемный шаг прямо во время стройки, не останавливая весь план.
- `PlanPreviewDialog`: рядом с каждым шагом в списке этапов строительства добавлена кнопка **«Убрать»**, чтобы исключать отдельные блоки ещё до запуска плана.

# Erekir Assistant 3.5.19 — Changelog

- `DefensePlanFactory`: добавлен выбор материала стен (`WallMaterial`: `AUTO`, `BERYLLIUM`, `TUNGSTEN`, `SURGE`, `CARBIDE`, `SHIELDED`) с поддержкой больших/малых стен, перегрузками `create`/`createAt`, сохранением выбранного материала для ручного указания точки на карте и автоматическим откатом на доступную стену с предупреждением, если выбранный материал ещё не открыт.
- `DefenseSetupDialog`: добавлена панель **«Материал стен»** с индикацией открытых и неоткрытых материалов.
- `MiningThreatAdvisor`: компактные защитные стенки около буров также учитывают выбранный материал стен (`preferredWallMaterial()`).

# Erekir Assistant 3.5.20 — Changelog

- `MiningPlanFactory`: отключено автоматическое добавление турелей и стен к планам добычи (`MiningThreatAdvisor.evaluateAndProtect` убран из авто-добычи; оценка угрозы сохранена только для выбора более безопасных жил).
- `GridPathfinder`, `DuctThroughputPlanner`, `PowerRouter`: добавлены штрафы за прокладку конвейеров, коллекторных шин и энергоузлов поверх напольной руды и вплотную перед неразработанной стенной рудой (1–2 тайла от стены), чтобы не перекрывать жилы для следующих буров.
- `DrillPacker` и `MiningPlanFactory`: улучшена упаковка буров на углах — добавлены отступные стартовые позиции лучевых буров (`beamSteps > coverage`) и сравнение отдачи между 3x3 и 2x2 бурами, чтобы на угловых участках помещались 2 бура вместо 1.

# Erekir Assistant 3.5.21 — Changelog

- `MiningLayoutOptimizer`: добавлена отдельная функция/модуль перебора вариантов расстановки буров (`optimizeDeposit` и `createOptimalPlan`) — симулирует одиночные, альтернативные (с обратной стороны) и гибридные (`large + compact`) схемы на жиле, оценивает добычу руды/сек, охват, доступность в ядре и стоимость ресурсов с инфраструктурой, выбирая вариант с максимальной добычей и минимальными затратами.
- `DuctThroughputPlanner` и `MiningPlanFactory`: добавлена поддержка смешанных размеров буров в одной жиле для гибридных схем.
- `MiningSetupDialog`: добавлен переключатель **«Оптимизатор вариантов (макс. руды / мин. ресурсов)»** и отдельная кнопка **«Оптимальный план (перебор вариантов)»**.

# Erekir Assistant 3.5.22 — Changelog

- `ArmyCommander` (улучшения эскорта бота):
  - при старте и ведении эскорта, если бот далеко от отряда (`> 120–140 px`), строй строится вокруг медианы отряда, а не у далёкой позиции бота;
  - во время боя (`anyAttacking`) бот удерживает позицию рядом с отрядом и не тянет строй вперёд под турели;
  - юниты, уже находящиеся в радиусе своего оружия, остаются в строю (`commandPosition`), не ломая построение рывками `commandTarget`;
  - в `computeGroundAwareWaypoint` добавлен штраф за прижатие к стенам для наземных юнитов и промежуточная цель до 70 тайлов на больших картах, если полный A* превышает лимит итераций.

# Erekir Assistant 3.5.23 — Changelog

- `CatapultNetworkPlanner`: добавлена система объединения всех грузовых катапульт (`PayloadMassDriver`, `largePayloadMassDriver`, `MassDriver`) в единую сеть:
  - кнопка **«Соединить все катапульты»** в главном меню (`AssistantDialog`) строит направленный граф ко всем приёмникам (у ядра, `PayloadUnloader`, `Unloader`, фабрик юнитов), связывает все несвязанные/разорванные катапульты, подводит питание (`PowerRouter`) и при необходимости ставит промежуточный ретранслятор;
  - в `ConnectPlanFactory` («Подключить блок к ядру») добавлено автоматическое связывание выбранной катапульты с ближайшим приёмником или постройка приёмной катапульты у ядра.
- `PlanCost`: шаги настройки/связывания уже построенных на карте блоков больше не засчитывают повторную стоимость постройки.

# Erekir Assistant 3.5.24 — Changelog

- `DuctThroughputPlanner` и `ConnectPlanFactory`:
  - добавлено распознавание смешанных линий ресурсов (например, с `PayloadUnloader`, `MassDriver` или нефильтрованного `Unloader`):
    - если потребитель (`Constructor`, завод, турель) стоит **вплотную** к смешанной линии, бот ставит на неё `UnderflowDuct` / `DuctRouter` без промежуточных конвейеров, чтобы потребитель забирал только нужный ему ресурс, не забивая ответвление остальными;
    - на смешанных линиях с удалённым потребителем бот больше не тянет длинный боковой конвейер без `Sorter` (чтобы линия не забивалась), предпочитая чистые линии или выводя явное предупреждение;
  - добавлена защита выходных портов нагрузки (`reservePayloadOutputPorts`) перед `Constructor`, `PayloadLoader`, `PayloadUnloader`, `UnitFactory` и `Reconstructor`;
  - живые линии теперь также корректно определяются от `PayloadUnloader`, `MassDriver` и `Unloader`.

# Erekir Assistant 3.5.25 — Changelog

- `ConnectPlanFactory`: добавлена проверка `hasAdjacentLiquidInputFor` и поддержка `ConsumeItemFilter` / `ConsumeLiquidFilter` для автоматического выбора подходящего ресурса и жидкости.

# Erekir Assistant 3.5.26 — Changelog

- `MiningPlanFactory`: вырезаны устаревшие методы печек и кластеров.
- `IndustryClusterPlanner`: создан новый планировщик индустриальных кластеров (4 ориентации, бесконфликтные магистрали предметов/жидкостей/вывода, тепловые зазоры в 3 тайла, расчёт буров по скорости рецепта).

# Erekir Assistant 3.5.27 — Changelog

- `HeatRouter` и `ProductionBalancer`: сверены и исправлены характеристики блоков по исходному коду Mindustry 160.4 (`carbide-crucible` = 40, `surge-crucible` = 40, `phase-synthesizer` = 32), сохранено частичное тепло в `HeatRouter`.
- Удалены остаточные классы `Gemini*` и `GeminiCommandDialog`, добавлены `UiIcons` и синхронизация правил Mindustry 160.4.

# Erekir Assistant 3.5.28 — Changelog

- `UnitProductionPlanFactory`: добавлен буфер вокруг ядра (`reserveCoreBuffer`), увеличен минимальный радиус (`10/14`) против скученности конструкторов у ядра.
- `UnitProductionPlanFactory` и `ConnectPlanFactory`: добавлена балансировка нагрузки производителей (`countProducerOutgoingConnections` + штраф `dist + load * 45.0`), чтобы конструкторы не подключались к одной и той же печке.
- `DuctThroughputPlanner` и `GridPathfinder`: передача `plannedItemMap()` и штрафы `+26/+16` за прокладку вплотную к чужим предметам для исключения смешивания ресурсов.

# Erekir Assistant 3.5.29 — Changelog (Этап 1)

- `MultiPortFactoryPlanner`: интегрированы тепловые подключения через `HeatRouter.routeHeatToRect`, раздельное подключение выхода продукции (`routeFactoryOutput`), проверка отсутствия конфликтов между портами (`hasPortConflicts`) и чистый метод `connectBuildingWithRoutes` с полным откатом промежуточных изменений при ошибке.
- `DuctThroughputPlanner`: добавлено глубокое копирование `Branch` в `Snapshot`/`restore` для надёжного транзакционного отката.
- `RecipeSolver`, `ConnectPlanFactory`, `UnitProductionPlanFactory`: подключено выделение отдельных `PortSlot` для каждого обязательного входа/выхода и откат состояния планировщиков при ошибке.
- Добавлены тесты `MultiPortFactoryPlannerIntegrationTest` (7 сценариев: 2/3 входа, предметы+жидкости, тепло, нехватка портов, сбой маршрута с откатом, отсутствие выхода).

# Erekir Assistant 3.5.30 — Changelog (Этап 2)

- Добавлен единый статус `ValidationStatus` (`VALID`, `INVALID`, `NOT_CHECKED`).
- `InfrastructureGraphValidator` и `PowerHeatValidator`: `null` или пустой граф, а также пустой/неподтверждённый отчёт всегда возвращают `NOT_CHECKED` и `valid() == false`.
- `AssistantPlan`, `PlanDiagnostics`, `PlanPreviewDialog`: передача статуса проверки и списка `uncheckedSections`, отображение непроверенных участков в UI, блокировка автостроительства при критическом `NOT_CHECKED`, поддержка предупреждений для намеренно открытых маршрутов (`allowIntentionalOpenEnds`).
- Добавлены тесты `InfrastructureValidationStatusTest`.

# Erekir Assistant 3.5.31 — Changelog (Этап 3 и Этап 6)

- `PowerHeatValidator`: разделена проверка соединения и достаточности мощности, добавлен покомпонентный баланс каждой сети (`PowerNetworkBalance`) с раздельным учётом существующих и планируемых генераторов и потребителей, проверкой конфигурации/топлива генераторов, геометрией `BeamNode`/`BeamTower` (`isBeamLinkClear`) и маркировкой неизвестных блоков как `NOT_CHECKED`.
- `PowerHeatValidator`: реализована полная модель тепла (`computeDistributedHeat`) — учёт суммарного ресурса источников, распределение без двойного учёта, учёт пропускной способности `HeatRouter`, разделение отсутствия подключения (`ERROR`) и нехватки/перегрузки тепла (`WARNING`).
- Добавлены тесты `PowerHeatBalanceAndModelTest`.

# Erekir Assistant 3.6.0 — Changelog (Этапы 4, 5, 7, 8)

- `ProductionBalancer`: реализован полный рекурсивный расчёт дерева рецептов (`analyzeRecursive`, `RecipeTreeNode`, `RecursiveBalanceReport`) с агрегацией общих ресурсов, учётом существующих мощностей, альтернативных рецептов, жидкостных входов/выходов, тепла, электричества, пропускной способности логистики, выявлением циклов и точных дефицитов (`ProductionBalancerRecursiveTest`).
- `InfrastructureGraphBuilder`: исключение заменяемых зданий по полному многоклеточному footprint (`buildWithReplacementFootprints`), фильтрация недействительных построек (`!b.isValid()`), предотвращение рёбер от устаревших узлов (`InfrastructureGraphBuilderTest`).
- `PlanRecoveryManager`: подтверждение выполненных prerequisites (`confirmedPrerequisitesCount`), дедупликация маршрутов (`deduplicatedCount`), полная повторная проверка восстановленного графа и пересчёт стоимости (`PlanRecoveryTest`).
- Документация: обновлены `mod.json`, `README.md`, `PROJECT_HANDOFF.txt`, `CHANGELOG.md` до версии `3.6.0`, удалены все упоминания `Gemini*`, разделены статусы кода/тестов/игровой проверки и описаны известные ограничения.

# Erekir Assistant 3.6.1 — Changelog

- `BaseCaptureTracker`:
  - добавлено сохранение и загрузка снимков вражеских и разрушенных баз в `Core.settings` с привязкой к сектору/карте (`serializeState`/`deserializeState`), чтобы база не забывалась после сохранения/перезапуска игры;
  - уменьшен интервал сканирования вражеских ядер и построек с 45 до 15 тиков и добавлено объединение снимков при разрушении ядра (`mergeIntoDestroyedBases`).
- `BaseCapturePlanFactory` и `AssistantPlan`:
  - заменён слишком жёсткий `SafeBuild.canPlace` на `canRebuildOnBaseTile` (не блокирует восстановление из-за внутренних защитных зон бывшей базы и корректно заменяет обломки `Team.derelict` через `ReplacePolicy.CAPTURE_ALLOWED_TARGET`);
  - для поэтапного восстановления (`ReconstructionStage != ALL`) включён режим `allowPartialInfrastructure`, чтобы открытые маршруты этапа не блокировали строительство.
- Добавлены тесты `BaseCaptureTrackerTest`.

# Erekir Assistant 3.6.2 — Changelog

- Исправлены 7 ошибок компиляции Java 17:
  - `MultiPortFactoryPlanner.reachesPort` и `HeatRouter.countExistingAdjacentHeat` сделаны `public`;
  - `MultiPortFactoryPlanner.scopeOccupiedToPort` принимает `Collection<Long>`;
  - `RecipeSolver`: восстановлено локальное объявление `lp` в `ensureFluidChain` и удалено дублирующее объявление в `tryAddProducer`.

# Erekir Assistant 3.6.3 — Changelog

- `PowerHeatValidator`: исправлено форматирование целых значений тепла в сообщении о нехватке тепла (`"3 тепла из требуемых 40"` вместо `"3.0"`).
- `BaseCaptureTrackerTest`: использован `Team.malis.id` вместо жёстко заданного ID команды.


---

# Erekir Assistant 3.7.0 — Changelog (2026-12-16)

## Этап 1 (3.6.2) — Полная интеграция многопортовых заводов
- `MultiPortFactoryPlanner.java`:
  - Добавлена проверка фактического направления соединений `hasValidPortDirection(...)` для предметных, жидкостных входов (`inwardDir()`) и выходов (`dir()` / запрет разворота внутрь завода).
  - Добавлена поддержка повторного подключения заводов (`alreadyConnectedLabels` и `detectConnectedLabels(...)`), позволяющая подключать недостающие порты без конфликта с уже подключёнными и без дублирования маршрутов.
- Тесты (`MultiPortFactoryPlannerIntegrationTest.java`): добавлены тесты `wrongPortDirectionFailsAndRollsBack` и `reconnectSkipsAlreadyConnectedPortsAndConnectsMissingOnes`.

## Этап 2 (3.6.3) — Корректность энергетического баланса
- `PowerHeatValidator.java`:
  - Дефицит мощности в энергетической сети (`compCons > compProd + 1f`) переведён из `WARNING`/`VALID` в `InfraIssue.Severity.ERROR` и `ValidationStatus.INVALID`.
  - Неподтверждённые характеристики блоков и генераторов без подтверждённого топлива/тепла сохраняют `ValidationStatus.NOT_CHECKED`.
- Тесты (`PowerHeatBalanceAndModelTest.java`): добавлен тест `insufficientPowerMarksNetworkInvalidAndNotValid`.

## Этап 3 (3.6.4) — Корректность ресурсного обеспечения
- `ProductionBalancer.java`:
  - Введён `SupplyStatus` (`CONFIRMED_SUFFICIENT`, `CONFIRMED_DEFICIT`, `UNCONFIRMED_SUPPLY`) и список `unconfirmedResources` в `RecursiveBalanceReport`.
  - Отсутствие данных о поставке сырьевых предметов или жидкостей больше не трактуется как нулевой дефицит (`balanced() == false` при наличии `unconfirmedResources`).
  - Исключён двойной учёт поставок и побочных жидких продуктов между ветками дерева через последовательное списание из `remainingSupply` и `remainingByproducts`.
- Тесты (`ProductionBalancerRecursiveTest.java`): добавлен тест `missingSupplyDataMarksUnconfirmedAndNotBalanced`.

## Этап 4 (3.6.5) — Альтернативные рецепты и оптимизация цепочки
- `ProductionBalancer.java`:
  - Реализована полная рекурсивная оценка альтернативных рецептов `selectBestRecipe(...)` / `evaluateCandidateChain(...)` с учётом существующих и новых заводов, промежуточных этапов, сырьевых ресурсов, дефицитов, энергии, тепла, жидкостей/побочных продуктов, лимитов логистики (`DUCT_CAPACITY_PER_SEC`, `REINFORCED_CONDUIT_CAPACITY_PER_SEC`) и защиты от циклов.
  - Причина выбора оптимального рецепта сохраняется в `RecursiveBalanceReport.recipeSelectionReasons()`.
- Тесты (`ProductionBalancerRecursiveTest.java`): добавлен тест `alternativeRecipeSelectsLowerTotalChainCost`.

## Этап 5 (3.6.6) — Распределение тепла
- `PowerHeatValidator.java`:
  - В `computeDistributedHeat(...)` заменено слепое равное деление на demand-aware распределение с учётом фактической потребности веток (`estimateHeatBranchDemand(...)`), пропускной способности `HeatRouter`/`HeatRedirector` и накопленного тепла от нескольких источников без повторного использования одного источника.
- Тесты (`PowerHeatBalanceAndModelTest.java`): добавлен тест `unequalHeatConsumersReceiveDemandCappedHeatWithoutWaste`.

## Этап 6 (3.6.7) — Восстановление планов и кэширование
- `PlanRecoveryManager.java` и `PerformanceCache.java`:
  - В `isStepBuiltInWorld(...)` добавлена проверка полного многотайлового footprint (`size x size`) блока и метод `hasWorldBlockConflict(...)` для фиксации изменённых блоков/конфигураций/ориентаций после создания плана с принудительной инвалидацией кэша.
  - В `PerformanceCache` добавлен метод `isGraphCacheFresh(team, steps)`.
- Тесты (`PlanRecoveryTest.java`, `PerformanceCacheTest.java`): добавлены тесты `recoveryDetectsChangedBlockConfigOrRotationAndPreservesRemainingOrder` и `graphCacheFreshnessBecomesFalseAfterInvalidation`.


---

# Erekir Assistant 3.7.1 — Changelog (2026-12-16)
- **Исправлена ложная ошибка `Неподтверждённый генератор: beam-node` / `payload-unloader`**:
  - `InfrastructureGraphBuilder.java`: `producesPower` теперь выставляется только для реальных генераторов (`b instanceof PowerGenerator`), а не для всех блоков с `b.outputsPower == true` (`BeamNode`, `PayloadUnloader`, ядро и др.).
  - `PowerHeatValidator.java`: `resolvePowerProduction(...)` для любого известного блока из `Vars.content`, не являющегося `PowerGenerator`, возвращает `0f` вместо `Float.NaN`; добавлена дополнительная защита от проверки `POWER_NODE` / `beam-node` / `beam-tower` / `payload-unloader` / `payload-loader` как генераторов.
  - Тесты (`PowerHeatBalanceAndModelTest.java`): добавлен тест `beamNodeAndPayloadUnloaderAreNeverTreatedAsUnknownGenerators`.


---

# Erekir Assistant 3.8.0 — Changelog (2026-12-16)

## Этапы 1–6 (ТЗ 3.7.1–3.8.0)
- **Этап 1 (Унификация многопортовых подключений)**: `MultiPortFactoryPlanner` — единый транзакционный механизм подключения с проверкой достижимости портов, отсутствия пересечений, фактического направления (`hasValidPortDirection`), повторного подключения и полного отката при неудаче.
- **Этап 2 (Полная проверка теплового баланса)**: `PowerHeatValidator` — demand-aware распределение тепла, исключение двойного учёта и повторного использования источников, разделение отсутствия соединения и дефицита, статус `NOT_CHECKED` при неизвестных тепловых блоках.
- **Этап 3 (Точная оптимизация рецептов)**: `ProductionBalancer` — оценка полной стоимости цепочки, учёт существующих заводов, общих промежуточных продуктов, ограниченных запасов, жидкостей и побочных продуктов, энергии, тепла, логистики и объяснение причин выбора.
- **Этап 4 (Пропускная способность логистики)**: `InfrastructureGraphValidator` — добавлена сквозная проверка пропускной способности предметных и жидкостных маршрутов (`validateLogisticsThroughput`, `validateWithThroughput`), выявление общих перегруженных участков и точных координат узких мест с ошибкой `INVALID`.
- **Этап 5 (Транзакционное автоисправление)**: `PowerHeatAutoFixer` — добавлен полный снимок изменяемого состояния `StateSnapshot`, откат `occupied` и `steps` при неудаче, `fixPlan` (исходный план не изменяется при провале) и идемпотентность повторного вызова.
- **Этап 6 (Финальная стабилизация 3.8.0)**:
  - Добавлены тесты перегруженных маршрутов в `InfrastructureGraphTest`, транзакционного отката и идемпотентности в `PowerHeatAutoFixerTest`, неизвестных тепловых блоков в `PowerHeatBalanceAndModelTest` и сквозной интеграционный тест `EndToEnd380Test`.
  - Синхронизированы `mod.json`, `build.gradle`, `ErekirAssistant.java`, `README.md`, `PROJECT_HANDOFF.txt`, `CHANGELOG.md`.


---

# Erekir Assistant 3.8.1 — Changelog (2026-12-16)
- **Исправлена логика строительства обороны (`DefensePlanFactory.java`)**:
  - Убраны пустые проходы в центре стены при отсутствии двери (`openCorridorMode` больше не оставляет дыру) и добавлена пошаговая герметизация `sealWallLineGaps(...)` компактными `1x1` стенами (`pickCompactWall`), закрывающая все 1-тайловые зазоры, диагональные стыки и края у скал.
  - Расширена резервация передней зоны перед стеной (`f = 1..6` по всей ширине стены ±4), чтобы конвейеры боеприпасов и трубы не обходили стену спереди под огнём врага и не проходили сквозь стену.
  - `findThreatCenterForPoint(...)` теперь использует ближайшее к точке наше ядро и учитывает ближайших реальных вражеских юнитов, спавны и вражеские ядра, не отворачивая рубеж от врага.
  - Тесты (`DefensePlanFactoryTest.java`): добавлен тест `orientPassDirectionAlwaysFacesTowardThreatNotAway`.


# Erekir Assistant 4.0.0 — Changelog (2026-12-16)

## Переработка под логику опытного игрока Эрекира (Этапы 1–5)
- **Добыча и логистика (3.9.0):** учёт качества песчаных стен (`Attribute.sand`) в `WorldTerrain` / `DrillPacker`, угловая паковка `BEAM`-буров, азот-буст и энергоприоритет стеновых жил в `MiningPlanFactory`, защита от «воздушной сцепки» `DuctBridge` в `GridPathfinder`, геометрически корректный `OverflowDuct`/`UnderflowDuct` в `DuctThroughputPlanner`, выбор `Unit Cargo Loader` vs `Payload Mass Driver` в `CatapultNetworkPlanner`.
- **Энергия, тепло и Неоплазма (3.9.1):** запрет ловушки `SlagIncinerator` и КПД-ранжирование нагревателей в `HeatRouter`, защита от энергодефицитной замены турбин на `VentCondenser` в `LiquidRouter`, контроль открытого дренажа `NeoplasiaReactor` в `PowerAuditor` и `PowerHeatValidator`.
- **Оборона и эшелонирование (3.9.2):** разделение турелей по ролям (`FRONTLINE`, `LONG_RANGE`, `ANTI_AIR`), `BuildTower` на рубежах, предупреждение об AoE-сплэше через узкие скалы в `DefensePlanFactory` и аудит флангового ПВО в `DefenseCoverageAdvisor`.
- **Юниты и армия (3.9.3):** подбор ветки под рельеф, учёт таймера `T3/T4` vs `T5`, контроль капа Ядер и ориентации `PayloadConveyor` в `UnitProductionPlanFactory`; хирургические рейды по снабжению/энергии/фабрикам в `TargetScorer`; синхронизация темпа и безопасная дистанция от собственного AoE-сплэша в `FormationUnitAI`.
- **Автопилот и алерты (4.0.0):** стратегические алерты в `AlertMonitor`, трекинг расширения карты после сноса вражеских Ядер в `BaseCaptureTracker`, пакетное планирование на паузе в `AutopilotController`.
- **Тесты:** добавлены `Stage1MiningLogistics390Test`, `Stage2PowerHeat391Test`, `Stage3Defense392Test`, `Stage4UnitsArmy393Test`, `Stage5AutopilotAlerts400Test`, `EndToEnd400Test`.


# Erekir Assistant 4.0.1 — Changelog (2026-12-16)

## Исправления по итогам аудита кода и стыковки с игрой
- `DefensePlanFactory`: убран мёртвый блок `if (false && turret == Blocks.lustre)`, восстановлено предупреждение об азоте для `Lustre`, снабжение боеприпасами переведено на послотовую проверку `turretSteps.get(i).resolveBlock()`, а в `totalPowerNeed` включены `BuildTower`, `RegenProjector`, `Radar` и `ShockwaveTower`.
- `MiningPlanFactory`: жёстко заблокирована отправка песка в Ядро при отсутствии кремниевых печей на карте (`skipOutputToCore = true`).
- `PowerAuditor`: исправлена обрезка хвоста дренажа `NeoplasiaReactor` перед стеной/занятым тайлом, чтобы выход неоплазмы всегда оставался открытым.
- `FormationUnitAI`: подключён реальный отступ `safeSplashStandOffDist` в `updateMovement()` для Т4–Т5 авиации (`quell`, `disrupt`).
- `AlertMonitor`: подключены стратегические проверки дефицита песка и заблокированного стока `NeoplasiaReactor` в `update()`.
- Синхронизированы версии `mod.json`, `ErekirAssistant` (тост загрузки) и `CHANGELOG.md` до `4.0.1`.


# Erekir Assistant 4.0.2 — Changelog (2026-12-16)

## Тройной аудит нестыковок и очистка кода
- **Очистка мёртвого кода и неиспользуемых переменных:**
  - `BaseCaptureTracker`: удалён неиспользуемый импорт `java.util.HashMap`.
  - `DefensePlanFactory`: удалён неиспользуемый приватный метод `isOutward(...)`.
  - `MiningPlanFactory`: удалён неиспользуемый приватный метод `hasAdjacentLogistics(...)`.
  - `DuctThroughputPlanner`: удалены неиспользуемые локальные переменные `endX`, `endY` в `tryBuildCollectorBus`.
  - `UnitProductionPlanFactory`: удалены неиспользуемые переменные `beforeModPower` и `chainReqs`.
- **Стыковка логики между модулями:**
  - `UnitProductionPlanFactory`: подключены `shouldPreferT3T4OverT5` (с учётом таймера волны и запаса кремния) и предупреждение `shouldBuildExtraCoreForCap` при приближении к лимиту юнитов.
  - `PowerHeatValidator`: в `validateAll(...)` подключена проверка `validateNeoplasiaDrain` для узлов `neoplasia-reactor` при наличии жидкостной сети или игрового мира.
  - `AutopilotController` + `ErekirAssistant`: подключён `consumeMapExpansionEvent()` -> `autopilot.onMapExpanded()` для сброса кэша и немедленной переоценки карты после сноса вражеского Ядра.
- **Синхронизация документации и версии:** обновлены `mod.json`, `ErekirAssistant`, `README.md`, `PROJECT_HANDOFF.txt` и `CHANGELOG.md` до `4.0.2`.


# Erekir Assistant 4.0.3 — Changelog (2026-12-16)

## Глубокий аудит по исходному коду Mindustry v8 (build 160.4) и апгрейд «мозга» бота
- **Добыча, энергия, тепло и логистика:**
  - `MiningPlanFactory`: исправлена потребность песка у `PhaseSynthesizer` (`12.0/с` вместо `3.0/с`), исправлена обязательная подача `Liquids.hydrogen` в `LargePlasmaBore` с опциональным бустом `Liquids.nitrogen`, добавлен аудит локальной энергии в `createUpgradePlan`.
  - `PowerAuditor`: исправлен радиус `BeamTower` (`23` вместо `24` согласно `Blocks.beamTower.range`).
  - `PowerHeatValidator`: добавлены недостающие блоки Эрекира в `ERIKIR_POWER_USE` (`vent-condenser`, `unit-cargo-loader`, `unit-repair-tower`, `shockwave-tower`) и убран искусственный лимит `60/120` тепла у `HeatConductor`/`HeatRouter`.
  - `LiquidRouter` и `LiquidThroughputPlanner`: добавлен откат `ReinforcedPump` при отказе маршрутизации водорода и `CyanogenSynthesizer` при отсутствии графита; исправлен комментарий стоимости `VentCondenser` (`30/с`).
- **Оборона и производство юнитов:**
  - `DefensePlanFactory`: добавлена подача `Liquids.nitrogen` к `BuildTower` (без неё КПД 0%), добавлена турель `Smite` во все ветки подбора и эшелоны, `Scathe` убран из ПВО-веса `airFit`, добавлено охлаждение водой для `Breach`/`Disperse`/`Titan`/`Scathe`, поддержка `Cyanogen` на `Sublimate`, многоуровневый подбор боеприпасов `preferredAmmo(turret, team, core)`, реалистичный порог `hasResourcePotential`, фикс коротких путей в `findChokepoint` и `SafeBuild.canPlace` для стен.
  - `MiningThreatAdvisor`: учёт `t.targetGround` на запланированных турелях (ПВО-турели больше не отменяют защиту бура), приоритет вольфрама для `Breach` у вольфрамовых буров.
  - `PayloadNetworkGraph` и `UnitProductionPlanFactory`: исправлена таблица размеров полезной нагрузки (`constructor -> 2`, `large-constructor -> 4`, сборщики/прайм -> `3`), исправлена проверка глубины рамки `11x11` в `hasClearExit`, и возврат `null` при невозможности запитать `BasicAssemblerModule`.
- **Боевой ИИ и таргетинг:**
  - `UnitClassifier`: `Elude` переклассифицирован как наземный ховер-танк (`FRONT_TANK`), чтобы не отправлять его через скалы как авиацию.
  - `TargetScorer`: добавлен высокий приоритет для вражеских `RegenProjector` и `BuildTower`, а также понижение приоритета обесточенных/пустых турелей.
  - `ArmyCommander`: исправлен баг сброса фокус-огня при входе в дистанцию стрельбы, исключён `Scathe` (`range > 600`) из проверки безопасности ремонта и атаки, добавлен штраф за урон от шлака в наземном A*.
- **API 160.4, алерты, выполнение и автопилот:**
  - `AlertMonitor`: исправлен ложный алерт взрыва `NeoplasiaReactor` (проверка периметра `5x5` на `±3` вместо `±2`), подавлены ложные алерты простоя фабрик при полном Ядре.
  - `PlanExecutor`: добавлен `Call.tileConfig` для сетевой синхронизации конфигураций и точная проверка `tileX/tileY/team` для мультитайловых блоков в `pruneUnreachableFrontPlans` и `queueNearbyLookahead`.
  - `AutopilotController`: убрано жёсткое отключение автопилота при частичном выполнении плана; в Фазе 2 добавлена диагностика дефицита энергии и песка при простаивающем кремнии.
  - `BaseCaptureTracker`: сохранение и восстановление `config` захваченных зданий при сохранении/перезагрузке сектора.


# Erekir Assistant 4.4.0 — Changelog (2026-12-17)

## Переработка производственного контура по итогам аудита 4.0.3 (этапы 4.1.0–4.4.0)
- **4.1.0 · Надёжная ресурсная логистика (`DuctThroughputPlanner`):**
  - В `Branch` добавлены поля `supplyPerSec` и `reservedPerSec`; добавлена перегрузка `recordPlannedRoute(item, routeSteps, supplyPerSec, reservedPerSec)` с откатом через `Snapshot`.
  - В `tapExistingItemLine(...)` добавлена жёсткая проверка `canTapPlannedBranch(...)`: ответвление отклоняется при превышении `SHARE_LOAD_THRESHOLD` (`11.25/с`) или известной мощности источника, а при успешном подключении `reservedPerSec` атомарно увеличивается.
  - В `findCandidateDonorDucts(...)` перегруженные линии и смешанные ветки (не вплотную к потребителю) отсекаются жёстким фильтром, а не просто штрафом.
  - `estimateLiveDuctLoad(...)` переведён с наивного подсчёта буров с непустым буфером на расчёт реальной производительности активных буров через `drillProducesItem` и `estimateDrillRate`.
- **4.2.0 · Пространственный планировщик (`SafeBuild`, `UnitProductionPlanFactory`):**
  - В `SafeBuild` добавлены `LayoutSpacing` (`COMPACT`, `STANDARD_GAP_1`, `CORRIDOR_GAP_2`) и `canPlaceWithBuffer(...)` с буфером вокруг footprint и исключением `allowedNeighbors` для предназначенных payload-конвейеров.
  - В `planAssemblerPayloads(...)` конструкторы (`Constructor`/`LargeConstructor`) проверяются с минимальным зазором в `1` свободный тайл (`STANDARD_GAP_1`).
  - В `tryBuildChainAt(...)` приоритет отдан соединению через `ReinforcedPayloadConveyor` (с сохранением места для обслуживания) перед вплотной (`flushStep`) установкой.
- **4.3.0 · Оптимизация добычи (`DrillSpec`, `MiningPlanFactory`, `DuctThroughputPlanner`):**
  - Добавлена единая формула `DrillSpec.effectiveRatePerSec(...)` с буст-множителями Эрекира.
  - `DuctThroughputPlanner` использует `effectivePlacedRate(...)` (приоритет `DrillPacker.Placed.rate()`), устраняя расхождение скорости буров между планировщиками.
  - В `MiningPlanFactory` добавлены `scoreDepositSystem(...)` и `createForDemand(...)` для подбора выгодного месторождения и минимального числа буров под целевой спрос (+15% запас).
- **4.4.0 · Надёжное производство юнитов (`UnitProductionPlanFactory`):**
  - Добавлены `computeInputDemandPerSec(...)` (замена фиксированного `1.5f` в `wireStageItemInputs`) и `isProducerReady(Building)` (проверка `enabled`, `!dead`, питания и `efficiency > 0.05f` у живых доноров `GenericCrafter`).
  - Запланированные маршруты от производителей регистрируются через `recordPlannedRoute(item, supply, SHARE_LOAD_THRESHOLD, reqDemandPerSec)`.
- **Тесты:** добавлен `ProductionLoop440Test.java` (5 сценариев по этапам 4.1.0–4.4.0).
