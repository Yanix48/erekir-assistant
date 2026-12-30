package erekirassistant.army;

import arc.math.Mathf;
import arc.math.geom.Vec2;
import erekirassistant.bot.AssistantBot;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Central troop commander for ErekirAssistant.
 * Manages formation previews, custom AI assignment, squad filters, bot escort,
 * safe RegenProjector lookup, fog-aware vanguard scouting, and patrol/intercept.
 */
public final class ArmyCommander {
    public record ArmyPreview(
        FormationType formation,
        float anchorX,
        float anchorY,
        float facingRad,
        Map<Integer, FormationGeometry.SlotTarget> slots,
        List<ThreatMap.TurretThreat> visibleTurrets,
        EnumMap<UnitRole, Integer> roleCounts,
        boolean targetInFog,
        int vanguardCount
    ) {
        public int totalUnits() {
            int sum = 0;
            for (int c : roleCounts.values()) sum += c;
            return sum;
        }
    }

    private AssistantBot bot;
    private FormationType selectedFormation = FormationType.LINE_PHALANX;
    private UnitFilter selectedFilter = UnitFilter.ALL;
    private FormationType activeFormation = FormationType.LINE_PHALANX;
    private UnitFilter activeFilter = UnitFilter.ALL;
    private boolean active;
    private boolean manualOrder;
    private boolean escortMode;
    private float baseAnchorX;
    private float baseAnchorY;
    private float currentAnchorX;
    private float currentAnchorY;
    private float activeFacingRad;

    private final Set<Integer> commandedUnitIds = new HashSet<>();
    private final Set<Integer> retreatingUnitIds = new HashSet<>();
    private Map<Integer, FormationGeometry.SlotTarget> currentSlots = new HashMap<>();
    private float lastFacingThreatX = Float.NaN;
    private float lastFacingThreatY = Float.NaN;
    private List<ThreatMap.TurretThreat> cachedTurrets = List.of();
    private ArmyPreview activePreview;
    private int tickCounter;
    private float escortTargetX;
    private float escortTargetY;
    private boolean hasEscortTarget;
    private float escortPaceSpeed = 3.2f;
    private int escortDecisionCounter;
    private List<int[]> cachedEscortPath = List.of();
    private float lastPathGoalX = Float.NaN;
    private float lastPathGoalY = Float.NaN;
    private boolean playerDirectMode;
    private boolean hasDirectTarget;
    private float directTargetX;
    private float directTargetY;

    public void setBot(AssistantBot bot) {
        this.bot = bot;
    }

    public FormationType selectedFormation() {
        return selectedFormation;
    }

    public void setSelectedFormation(FormationType formation) {
        if (formation != null) this.selectedFormation = formation;
    }

    public UnitFilter selectedFilter() {
        return selectedFilter;
    }

    public void setSelectedFilter(UnitFilter filter) {
        if (filter != null) this.selectedFilter = filter;
    }

    public boolean isActive() {
        return active && !commandedUnitIds.isEmpty();
    }

    public boolean isManualOrder() {
        return manualOrder && isActive();
    }

    public boolean isEscortMode() {
        return escortMode && isActive();
    }

    public boolean hasEscortTarget() {
        return hasEscortTarget && isEscortMode();
    }

    public float escortTargetX() {
        return escortTargetX;
    }

    public float escortTargetY() {
        return escortTargetY;
    }

    public float escortMaxMoveSpeed(float baseSpeed) {
        return Math.min(baseSpeed, escortPaceSpeed);
    }

    public boolean isPlayerDirectMode() {
        return playerDirectMode;
    }

    public boolean hasDirectTarget() {
        return playerDirectMode && hasDirectTarget && isActive();
    }

    public float directTargetX() {
        return directTargetX;
    }

    public float directTargetY() {
        return directTargetY;
    }

    public void setPlayerDirectMode(boolean enabled, Team team) {
        this.playerDirectMode = enabled;
        if (!enabled) {
            hasDirectTarget = false;
            releaseAll();
            return;
        }
        hasDirectTarget = false;
        if (team != null) {
            List<Unit> units = collectCombatUnits(team, selectedFilter);
            if (!units.isEmpty()) {
                float sx = bot != null && bot.unit() != null ? bot.unit().x : (Vars.player != null ? Vars.player.x : units.get(0).x);
                float sy = bot != null && bot.unit() != null ? bot.unit().y : (Vars.player != null ? Vars.player.y : units.get(0).y);
                ArmyPreview preview = buildPreviewWithFilter(team, selectedFormation, selectedFilter, sx, sy);
                startOrder(team, preview, selectedFilter, true, false);
                this.playerDirectMode = true;
            }
        }
    }

    public void commandDirectTo(Team team, float wx, float wy) {
        if (team == null) return;
        this.playerDirectMode = true;
        this.directTargetX = wx;
        this.directTargetY = wy;
        this.hasDirectTarget = true;
        this.cachedEscortPath = List.of();
        this.lastPathGoalX = Float.NaN;
        this.lastPathGoalY = Float.NaN;

        List<Unit> units = collectCombatUnits(team, selectedFilter);
        if (units.isEmpty()) return;

        if (!isActive() || !escortMode) {
            float sx = bot != null && bot.unit() != null ? bot.unit().x : units.get(0).x;
            float sy = bot != null && bot.unit() != null ? bot.unit().y : units.get(0).y;
            cachedTurrets = ThreatMap.visibleEnemyTurrets(team);
            FormationType initial = chooseEscortFormation(team, units, sx, sy, new float[]{wx, wy});
            ArmyPreview preview = buildPreviewWithFilter(team, initial, selectedFilter, sx, sy);
            startOrder(team, preview, selectedFilter, true, true);
            this.playerDirectMode = true;
            this.directTargetX = wx;
            this.directTargetY = wy;
            this.hasDirectTarget = true;
        }
        if (isActive()) {
            updateEscortTactics(team, units);
        }
    }

    public FormationType activeFormation() {
        return activeFormation;
    }

    public float activeFacingRad() {
        return activeFacingRad;
    }

    public float currentAnchorX() {
        return currentAnchorX;
    }

    public float currentAnchorY() {
        return currentAnchorY;
    }

    public int commandedCount() {
        return commandedUnitIds.size();
    }

    public ArmyPreview activePreview() {
        return activePreview;
    }

    public void setPreview(ArmyPreview preview) {
        this.activePreview = preview;
    }

    public void clearPreview() {
        this.activePreview = null;
    }

    public FormationGeometry.SlotTarget slotFor(int unitId) {
        return currentSlots.get(unitId);
    }

    public Map<Integer, FormationGeometry.SlotTarget> currentSlots() {
        return currentSlots;
    }

    public List<ThreatMap.TurretThreat> cachedVisibleTurrets() {
        return cachedTurrets;
    }

    public List<Unit> collectCombatUnits(Team team) {
        return collectCombatUnits(team, selectedFilter);
    }

    public List<Unit> collectCombatUnits(Team team, UnitFilter filter) {
        List<Unit> list = new ArrayList<>();
        if (team == null || Groups.unit == null) return list;
        UnitFilter eff = filter != null ? filter : UnitFilter.ALL;
        for (Unit u : Groups.unit) {
            if (u == null || u.dead || !u.isAdded() || u.team != team) continue;
            if (u.isPlayer()) continue;
            UnitRole role = UnitClassifier.classify(u);
            if (eff.matches(role)) {
                list.add(u);
            }
        }
        return list;
    }

    public EnumMap<UnitRole, Integer> countByRole(List<Unit> units) {
        EnumMap<UnitRole, Integer> counts = new EnumMap<>(UnitRole.class);
        for (UnitRole role : UnitRole.values()) {
            if (role.isCombat()) counts.put(role, 0);
        }
        for (Unit u : units) {
            UnitRole role = UnitClassifier.classify(u);
            if (role.isCombat()) {
                counts.put(role, counts.getOrDefault(role, 0) + 1);
            }
        }
        return counts;
    }

    public ArmyPreview buildPreview(Team team, FormationType formation, float targetX, float targetY) {
        return buildPreviewWithFilter(team, formation, selectedFilter, targetX, targetY);
    }

    private ArmyPreview buildPreviewWithFilter(Team team, FormationType formation, UnitFilter filter, float targetX, float targetY) {
        List<Unit> units = collectCombatUnits(team, filter);
        EnumMap<UnitRole, Integer> counts = countByRole(units);
        List<ThreatMap.TurretThreat> turrets = ThreatMap.visibleEnemyTurrets(team);

        float facing = computeFacing(team, targetX, targetY);
        boolean targetInFog = !FogHelper.isDiscoveredWorld(team, targetX, targetY);
        boolean fogAhead = targetInFog || isFogAhead(team, targetX, targetY, facing);

        List<FormationGeometry.UnitSpec> specs = toSpecs(units);
        Map<Integer, FormationGeometry.SlotTarget> rawSlots = FormationGeometry.computeSlots(
            formation, targetX, targetY, facing, fogAhead, specs
        );
        Map<Integer, FormationGeometry.SlotTarget> snapped = snapSlotsToWorld(units, rawSlots);

        int vanguards = 0;
        for (FormationGeometry.SlotTarget s : snapped.values()) {
            if (s.vanguardScout()) vanguards++;
        }

        return new ArmyPreview(formation, targetX, targetY, facing, snapped, turrets, counts, targetInFog, vanguards);
    }

    public void executeOrder(Team team, ArmyPreview preview) {
        startOrder(team, preview, selectedFilter, true, false);
    }

    public void startEscortBot(Team team) {
        if (team == null) return;
        float bx = bot != null && bot.unit() != null ? bot.unit().x : (Vars.player != null ? Vars.player.x : 0f);
        float by = bot != null && bot.unit() != null ? bot.unit().y : (Vars.player != null ? Vars.player.y : 0f);
        List<Unit> units = collectCombatUnits(team, selectedFilter);
        float ax = bx;
        float ay = by;
        if (!units.isEmpty()) {
            float[] med = computeSquadMedian(units);
            if (Mathf.dst(bx, by, med[0], med[1]) > 120f) {
                ax = med[0];
                ay = med[1];
            }
        }
        cachedTurrets = ThreatMap.visibleEnemyTurrets(team);
        float[] enemy = findEnemyTargetWorld(team, ax, ay);
        FormationType initial = chooseEscortFormation(team, units, ax, ay, enemy);
        ArmyPreview preview = buildPreviewWithFilter(team, initial, selectedFilter, ax, ay);
        startOrder(team, preview, selectedFilter, true, true);
        escortDecisionCounter = 0;
        if (isActive() && !units.isEmpty()) {
            updateEscortTactics(team, units);
        }
    }

    public void issueAutopilotOrder(Team team, FormationType formation, float x, float y) {
        if (team == null || (manualOrder && isActive())) return;
        List<Unit> units = collectCombatUnits(team, UnitFilter.ALL);
        if (units.isEmpty()) return;

        // If already running in autopilot mode, update anchor/formation seamlessly without resetting unit AI state
        if (isActive() && !manualOrder && activeFilter == UnitFilter.ALL) {
            this.activeFormation = formation;
            this.baseAnchorX = x;
            this.baseAnchorY = y;
            this.currentAnchorX = x;
            this.currentAnchorY = y;
            this.activeFacingRad = computeFacing(team, x, y);
            this.cachedTurrets = ThreatMap.visibleEnemyTurrets(team);

            for (Unit u : units) {
                if (!commandedUnitIds.contains(u.id)) {
                    commandedUnitIds.add(u.id);
                    assignUnitController(u);
                }
            }
            boolean fogAhead = !FogHelper.isDiscoveredWorld(team, x, y) || isFogAhead(team, x, y, activeFacingRad);
            Map<Integer, FormationGeometry.SlotTarget> raw = FormationGeometry.computeSlots(
                formation, x, y, activeFacingRad, fogAhead, toSpecs(units)
            );
            this.currentSlots = snapSlotsToWorld(units, raw);
            return;
        }

        ArmyPreview preview = buildPreviewWithFilter(team, formation, UnitFilter.ALL, x, y);
        startOrder(team, preview, UnitFilter.ALL, false, false);
    }

    private void startOrder(Team team, ArmyPreview preview, UnitFilter filter, boolean manual, boolean escort) {
        if (preview == null || team == null) return;
        releaseAll();

        this.activeFormation = preview.formation();
        this.selectedFormation = preview.formation();
        this.activeFilter = filter != null ? filter : UnitFilter.ALL;
        this.manualOrder = manual;
        this.escortMode = escort;
        this.baseAnchorX = preview.anchorX();
        this.baseAnchorY = preview.anchorY();
        this.currentAnchorX = preview.anchorX();
        this.currentAnchorY = preview.anchorY();
        this.activeFacingRad = preview.facingRad();
        this.cachedTurrets = preview.visibleTurrets();
        this.currentSlots = new HashMap<>(preview.slots());

        List<Unit> units = collectCombatUnits(team, this.activeFilter);
        for (Unit u : units) {
            if (!currentSlots.containsKey(u.id)) continue;
            commandedUnitIds.add(u.id);
            assignUnitController(u);
            FormationGeometry.SlotTarget slot = currentSlots.get(u.id);
            if (slot != null && u.isCommandable()) {
                u.command().commandPosition(new Vec2(slot.x(), slot.y()));
            }
        }

        this.active = !commandedUnitIds.isEmpty();
        this.activePreview = null;
    }

    public void releaseAll() {
        if (Groups.unit != null && !commandedUnitIds.isEmpty()) {
            for (Unit u : Groups.unit) {
                if (u == null || !commandedUnitIds.contains(u.id)) continue;
                if (u.controller() instanceof FormationUnitAI) {
                    u.resetController();
                }
                if (u.isCommandable() && u.command() != null) {
                    u.command().targetPos = null;
                }
            }
        }
        commandedUnitIds.clear();
        retreatingUnitIds.clear();
        currentSlots.clear();
        lastFacingThreatX = Float.NaN;
        lastFacingThreatY = Float.NaN;
        active = false;
        manualOrder = false;
        escortMode = false;
        hasEscortTarget = false;
        escortDecisionCounter = 0;
        cachedEscortPath = List.of();
        lastPathGoalX = Float.NaN;
        lastPathGoalY = Float.NaN;
        playerDirectMode = false;
        hasDirectTarget = false;
    }

    public void reset() {
        commandedUnitIds.clear();
        retreatingUnitIds.clear();
        currentSlots.clear();
        lastFacingThreatX = Float.NaN;
        lastFacingThreatY = Float.NaN;
        cachedTurrets = List.of();
        activePreview = null;
        active = false;
        manualOrder = false;
        escortMode = false;
        hasEscortTarget = false;
        escortDecisionCounter = 0;
        cachedEscortPath = List.of();
        lastPathGoalX = Float.NaN;
        lastPathGoalY = Float.NaN;
        playerDirectMode = false;
        hasDirectTarget = false;
    }

    public void update() {
        if (!active || Vars.player == null || Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) return;
        if (tickCounter++ % 10 != 0) return;

        Team team = Vars.player.team();
        List<Unit> activeUnits = new ArrayList<>();
        Set<Integer> aliveIds = new HashSet<>();

        boolean autoReinforce = !manualOrder || activeFormation == FormationType.PATROL_INTERCEPT || escortMode;
        if (Groups.unit != null) {
            for (Unit u : Groups.unit) {
                if (u == null || u.dead || !u.isAdded() || u.team != team) continue;
                if (u.isPlayer()) continue;
                if (!u.isCommandable() && !(u.controller() instanceof FormationUnitAI) && UnitClassifier.classify(u) != UnitRole.AIR_SIEGE) continue;
                boolean already = commandedUnitIds.contains(u.id);
                if (!already) {
                    if (!autoReinforce) continue;
                    UnitRole role = UnitClassifier.classify(u);
                    if (!activeFilter.matches(role)) continue;
                    commandedUnitIds.add(u.id);
                    assignUnitController(u);
                }
                activeUnits.add(u);
                aliveIds.add(u.id);
            }
        }

        commandedUnitIds.retainAll(aliveIds);
        retreatingUnitIds.retainAll(aliveIds);
        if (commandedUnitIds.isEmpty()) {
            active = false;
            manualOrder = false;
            escortMode = false;
            hasEscortTarget = false;
            currentSlots.clear();
            return;
        }

        cachedTurrets = ThreatMap.visibleEnemyTurrets(team);

        if (escortMode && bot != null && bot.unit() != null && bot.unit().isAdded() && !bot.unit().dead) {
            updateEscortTactics(team, activeUnits);
            float[] med = computeSquadMedian(activeUnits);
            float botToSquad = Mathf.dst(bot.unit().x, bot.unit().y, med[0], med[1]);
            float rawAx = botToSquad > 140f ? med[0] : bot.unit().x;
            float rawAy = botToSquad > 140f ? med[1] : bot.unit().y;
            float[] safeAnchor = clampAnchorToPassableGround(activeUnits, rawAx, rawAy);
            baseAnchorX = safeAnchor[0];
            baseAnchorY = safeAnchor[1];
            currentAnchorX = baseAnchorX;
            currentAnchorY = baseAnchorY;
            float[] threat = (playerDirectMode && hasDirectTarget)
                ? new float[]{directTargetX, directTargetY}
                : findEnemyTargetWorld(team, currentAnchorX, currentAnchorY);
            if (threat != null) {
                updateFacingIfShifted(threat[0], threat[1]);
            }
        } else if (activeFormation == FormationType.PATROL_INTERCEPT) {
            updatePatrolInterceptAnchor(team);
        } else {
            currentAnchorX = baseAnchorX;
            currentAnchorY = baseAnchorY;
            float[] threat = ThreatMap.nearestVisibleThreat(team, currentAnchorX, currentAnchorY);
            if (threat != null && Mathf.dst(currentAnchorX, currentAnchorY, threat[0], threat[1]) <= 420f) {
                updateFacingIfShifted(threat[0], threat[1]);
            }
        }

        boolean fogAhead = !FogHelper.isDiscoveredWorld(team, currentAnchorX, currentAnchorY)
            || isFogAhead(team, currentAnchorX, currentAnchorY, activeFacingRad);

        Map<Integer, FormationGeometry.SlotTarget> raw = FormationGeometry.computeSlots(
            activeFormation, currentAnchorX, currentAnchorY, activeFacingRad, fogAhead, toSpecs(activeUnits)
        );
        currentSlots = snapSlotsToWorld(activeUnits, raw);
        for (Unit u : activeUnits) {
            if (!u.isCommandable() || u.command() == null) continue;
            FormationGeometry.SlotTarget slot = currentSlots.get(u.id);
            if (slot == null) continue;

            // 1. Low-HP repair retreat with hysteresis
            float hpRatio = u.maxHealth > 0f ? (u.health / u.maxHealth) : 1f;
            boolean alreadyRetreating = retreatingUnitIds.contains(u.id);
            float[] repairPt = (hpRatio < 0.99f || alreadyRetreating) ? findNearestRepairPoint(team, u.x, u.y) : null;
            boolean retreating = false;
            if (repairPt != null) {
                retreating = FormationUnitAI.nextRetreatState(
                    alreadyRetreating, hpRatio, activeFormation, slot.vanguardScout()
                );
            }
            if (retreating && repairPt != null) {
                retreatingUnitIds.add(u.id);
                if (u.command().targetPos == null || u.command().targetPos.dst(repairPt[0], repairPt[1]) > 24f) {
                    u.command().commandPosition(new Vec2(repairPt[0], repairPt[1]));
                }
                continue;
            } else {
                retreatingUnitIds.remove(u.id);
            }

            // 2. Siege kiting: keep long-range/air-siege units outside turret range
            float goalX = slot.x();
            float goalY = slot.y();
            boolean shouldKite = slot.role() != UnitRole.FRONT_TANK && (
                activeFormation == FormationType.SIEGE_KITE
                || slot.role() == UnitRole.AIR_SIEGE
                || (slot.role() == UnitRole.MECH_SUPPORT && UnitClassifier.isSiegeLongRange(u.type)
                    && activeFormation != FormationType.WEDGE_BREACH)
            );
            if (shouldKite) {
                float[] kite = adjustGoalOutsideTurrets(u, goalX, goalY);
                goalX = kite[0];
                goalY = kite[1];
            }

            // 3. Focus-fire engagement when near formation slot or in breach/intercept
            Teamc bestTarget = TargetScorer.findBestTarget(u, activeFormation);
            float engageDist = Math.max(u.range() * 1.35f, 220f);
            boolean nearSlot = u.dst(goalX, goalY) <= Math.max(64f, u.range() * 0.45f);
            boolean aggressiveMode = activeFormation == FormationType.WEDGE_BREACH
                || activeFormation == FormationType.PATROL_INTERCEPT;
            if (bestTarget != null && (nearSlot || aggressiveMode) && u.within(bestTarget, engageDist)) {
                boolean inWeaponRange = u.within(bestTarget, Math.max(24f, u.range() * 0.92f));
                boolean targetInShortTurret = false;
                for (ThreatMap.TurretThreat tt : cachedTurrets) {
                    if (tt.range() > 600f) continue;
                    if (Mathf.dst(bestTarget.x(), bestTarget.y(), tt.x(), tt.y()) <= tt.range() + 8f) {
                        targetInShortTurret = true;
                        break;
                    }
                }
                boolean safeToCharge = !shouldKite && !inWeaponRange && !targetInShortTurret;
                if ((inWeaponRange && !shouldKite) || (safeToCharge && (aggressiveMode || escortMode))) {
                    if (u.command().attackTarget != bestTarget) {
                        u.command().commandTarget(bestTarget);
                    }
                    continue;
                }
            }

            // 4. Move to formation slot with anti-jitter threshold (48px in escort so CommandAI doesn't stutter)
            float recheckDst = escortMode ? 48f : 24f;
            if (u.command().attackTarget != null
                || u.command().targetPos == null
                || u.command().targetPos.dst(goalX, goalY) > recheckDst) {
                u.command().commandPosition(new Vec2(goalX, goalY));
            }
        }
    }

    private void updateEscortTactics(Team team, List<Unit> activeUnits) {
        if (team == null || activeUnits == null || activeUnits.isEmpty() || bot == null || bot.unit() == null) {
            hasEscortTarget = false;
            return;
        }

        // 1. Collect non-retreating combat units and compute median position (avoids placing centroid over slag lakes)
        List<Unit> squad = new ArrayList<>(activeUnits.size());
        for (Unit u : activeUnits) {
            if (!retreatingUnitIds.contains(u.id)) squad.add(u);
        }
        if (squad.isEmpty()) squad.addAll(activeUnits);

        List<Float> xs = new ArrayList<>(squad.size());
        List<Float> ys = new ArrayList<>(squad.size());
        for (Unit u : squad) {
            xs.add(u.x);
            ys.add(u.y);
        }
        xs.sort(Float::compare);
        ys.sort(Float::compare);
        float squadX = xs.get(xs.size() / 2);
        float squadY = ys.get(ys.size() / 2);

        // 2. Destination: player's RMB target if in direct command mode, else nearest enemy
        float[] enemy = (playerDirectMode && hasDirectTarget)
            ? new float[]{directTargetX, directTargetY}
            : findEnemyTargetWorld(team, squadX, squadY);
        if (enemy == null) {
            hasEscortTarget = false;
            return;
        }

        // 3. Dynamically decide how units form up based on squad roles and nearby enemy defenses
        boolean reeval = (escortDecisionCounter++ % 4 == 0);
        if (reeval) {
            activeFormation = chooseEscortFormation(team, squad, squadX, squadY, enemy);
        }

        // 4. Plan turret-bypassing / flanking goal, then follow a walkable ground path around slag & walls
        float[] goal = chooseTacticalApproachPoint(squad, squadX, squadY, enemy[0], enemy[1]);
        float[] wp = computeGroundAwareWaypoint(squad, squadX, squadY, goal[0], goal[1], reeval);
        float wx = wp[0];
        float wy = wp[1];

        // 5. Strict pacing: cap bot speed below slowest unit in squad and wait if squad lags or fights
        float botX = bot.unit().x;
        float botY = bot.unit().y;
        float sumDist = 0f;
        float maxDist = 0f;
        float minSpeed = 3.0f;
        boolean anyAttacking = false;
        for (Unit u : squad) {
            float d = Mathf.dst(botX, botY, u.x, u.y);
            sumDist += d;
            if (d > maxDist) maxDist = d;
            if (u.type != null && u.type.speed > 0.1f && u.type.speed < minSpeed) {
                minSpeed = u.type.speed;
            }
            if (u.isCommandable() && u.command() != null && u.command().attackTarget != null) {
                anyAttacking = true;
            }
        }
        float avgDist = sumDist / squad.size();
        float maxLeadSpeed = Math.max(0.8f, Math.min(2.3f, minSpeed * 0.85f));

        if (anyAttacking) {
            // Hold position right with the squad while fighting so we don't pull units into turrets
            float[] safeHold = clampAnchorToPassableGround(squad, squadX, squadY);
            escortTargetX = safeHold[0];
            escortTargetY = safeHold[1];
            escortPaceSpeed = Mathf.dst(botX, botY, escortTargetX, escortTargetY) > 48f ? 1.8f : 0f;
        } else if (avgDist > 115f || (squad.size() > 1 && maxDist > 210f)) {
            float dx = wx - squadX;
            float dy = wy - squadY;
            float len = Mathf.len(dx, dy);
            float stageX = len > 1f ? squadX + (dx / len) * 32f : squadX;
            float stageY = len > 1f ? squadY + (dy / len) * 32f : squadY;
            float[] safeStage = clampAnchorToPassableGround(squad, stageX, stageY);
            escortTargetX = safeStage[0];
            escortTargetY = safeStage[1];
            escortPaceSpeed = Mathf.dst(botX, botY, escortTargetX, escortTargetY) > 40f ? 2.2f : 0f;
        } else if (avgDist > 80f) {
            escortTargetX = wx;
            escortTargetY = wy;
            escortPaceSpeed = maxLeadSpeed * 0.65f;
        } else {
            escortTargetX = wx;
            escortTargetY = wy;
            escortPaceSpeed = maxLeadSpeed;
        }
        hasEscortTarget = true;
    }

    private static float[] computeSquadMedian(List<Unit> squad) {
        if (squad == null || squad.isEmpty()) return new float[]{0f, 0f};
        List<Float> xs = new ArrayList<>(squad.size());
        List<Float> ys = new ArrayList<>(squad.size());
        for (Unit u : squad) {
            xs.add(u.x);
            ys.add(u.y);
        }
        xs.sort(Float::compare);
        ys.sort(Float::compare);
        return new float[]{xs.get(xs.size() / 2), ys.get(ys.size() / 2)};
    }

    private boolean hasGroundUnits(List<Unit> units) {
        for (Unit u : units) {
            if (u != null && !u.isFlying() && !(u.type != null && u.type.hovering)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasHoverUnits(List<Unit> units) {
        for (Unit u : units) {
            if (u != null && !u.isFlying() && u.type != null && u.type.hovering) {
                return true;
            }
        }
        return false;
    }

    private float[] clampAnchorToPassableGround(List<Unit> units, float wx, float wy) {
        if (Vars.world == null) return new float[]{wx, wy};
        boolean ground = hasGroundUnits(units);
        boolean hover = !ground && hasHoverUnits(units);
        if (!ground && !hover) return new float[]{wx, wy};
        int tx = Vars.world.toTile(wx);
        int ty = Vars.world.toTile(wy);
        if (isPassableSlot(tx, ty, UnitRole.FRONT_TANK, hover, 0)) {
            return new float[]{wx, wy};
        }
        int[] free = findNearestPassableTile(tx, ty, UnitRole.FRONT_TANK, hover, 0, 24);
        if (free != null) {
            return new float[]{free[0] * Vars.tilesize, free[1] * Vars.tilesize};
        }
        return new float[]{wx, wy};
    }

    private float[] computeGroundAwareWaypoint(
        List<Unit> squad, float squadX, float squadY, float goalX, float goalY, boolean forceRecompute
    ) {
        if (Vars.world == null) return new float[]{goalX, goalY};
        boolean ground = hasGroundUnits(squad);
        boolean hover = !ground && hasHoverUnits(squad);
        if (!ground && !hover) {
            return new float[]{goalX, goalY};
        }

        int w = Vars.world.width();
        int h = Vars.world.height();
        boolean goalShifted = Float.isNaN(lastPathGoalX)
            || Mathf.dst(goalX, goalY, lastPathGoalX, lastPathGoalY) > 64f;

        if (forceRecompute || goalShifted || cachedEscortPath.isEmpty()) {
            lastPathGoalX = goalX;
            lastPathGoalY = goalY;

            int sx = Mathf.clamp(Vars.world.toTile(squadX), 0, w - 1);
            int sy = Mathf.clamp(Vars.world.toTile(squadY), 0, h - 1);
            if (!isPassableSlot(sx, sy, UnitRole.FRONT_TANK, hover, 0)) {
                int[] sFree = findNearestPassableTile(sx, sy, UnitRole.FRONT_TANK, hover, 0, 20);
                if (sFree != null) {
                    sx = sFree[0];
                    sy = sFree[1];
                }
            }

            int gx = Mathf.clamp(Vars.world.toTile(goalX), 0, w - 1);
            int gy = Mathf.clamp(Vars.world.toTile(goalY), 0, h - 1);
            if (!isPassableSlot(gx, gy, UnitRole.FRONT_TANK, hover, 0)) {
                int[] gFree = findNearestPassableTile(gx, gy, UnitRole.FRONT_TANK, hover, 0, 20);
                if (gFree != null) {
                    gx = gFree[0];
                    gy = gFree[1];
                }
            }

            boolean[][] blocked = new boolean[w][h];
            double[][] extraCost = new double[w][h];
            for (int x = 0; x < w; x++) {
                for (int y = 0; y < h; y++) {
                    Tile t = Vars.world.tile(x, y);
                    boolean deep = ground && t != null && t.floor() != null && t.floor().isDeep();
                    blocked[x][y] = t == null || t.solid() || deep;
                    if (!blocked[x][y] && ground && t.floor() != null && t.floor().damageTaken > 0f) {
                        extraCost[x][y] += 40.0; // avoid shallow slag/damaging floors when alternatives exist
                    }
                }
            }
            blocked[sx][sy] = false;
            blocked[gx][gy] = false;

            // Add soft wall-clearance penalty so multi-tile units stay in the middle of corridors
            if (ground) {
                for (int x = 1; x < w - 1; x++) {
                    for (int y = 1; y < h - 1; y++) {
                        if (blocked[x][y]) continue;
                        if (blocked[x + 1][y] || blocked[x - 1][y] || blocked[x][y + 1] || blocked[x][y - 1]) {
                            extraCost[x][y] += 4.0;
                        }
                    }
                }
            }

            // Penalize tiles inside enemy turret ranges so the ground path routes around defenses
            for (ThreatMap.TurretThreat tt : cachedTurrets) {
                if (tt.range() > 600f) continue;
                int tr = (int) Math.ceil((tt.range() + 24f) / Vars.tilesize);
                int cx = Vars.world.toTile(tt.x());
                int cy = Vars.world.toTile(tt.y());
                for (int dx = -tr; dx <= tr; dx++) {
                    for (int dy = -tr; dy <= tr; dy++) {
                        int px = cx + dx;
                        int py = cy + dy;
                        if (px < 0 || py < 0 || px >= w || py >= h || blocked[px][py]) continue;
                        if (dx * dx + dy * dy <= tr * tr) {
                            extraCost[px][py] += 18.0;
                        }
                    }
                }
            }

            List<int[]> path = GridPathfinder.findGridPath(w, h, blocked, extraCost, sx, sy, gx, gy);
            if ((path == null || path.isEmpty()) && Mathf.dst(sx, sy, gx, gy) > 70f) {
                // Retry with an intermediate goal within 70 tiles so A* never runs out of iterations on huge maps
                float ang = Mathf.atan2(gy - sy, gx - sx);
                int ix = Mathf.clamp(sx + Math.round(Mathf.cos(ang) * 70f), 0, w - 1);
                int iy = Mathf.clamp(sy + Math.round(Mathf.sin(ang) * 70f), 0, h - 1);
                int[] iFree = findNearestPassableTile(ix, iy, UnitRole.FRONT_TANK, hover, 0, 20);
                if (iFree != null) {
                    blocked[iFree[0]][iFree[1]] = false;
                    path = GridPathfinder.findGridPath(w, h, blocked, extraCost, sx, sy, iFree[0], iFree[1]);
                }
            }
            cachedEscortPath = path != null ? path : List.of();
        }

        if (cachedEscortPath.isEmpty()) {
            return clampAnchorToPassableGround(squad, goalX, goalY);
        }

        int squadTx = Vars.world.toTile(squadX);
        int squadTy = Vars.world.toTile(squadY);
        int closestIdx = 0;
        double bestD2 = Double.MAX_VALUE;
        for (int i = 0; i < cachedEscortPath.size(); i++) {
            int[] pt = cachedEscortPath.get(i);
            double dx = pt[0] - squadTx;
            double dy = pt[1] - squadTy;
            double d2 = dx * dx + dy * dy;
            if (d2 < bestD2) {
                bestD2 = d2;
                closestIdx = i;
            }
        }
        int lookIdx = Math.min(cachedEscortPath.size() - 1, closestIdx + 14);
        int[] wp = cachedEscortPath.get(lookIdx);
        return new float[]{wp[0] * Vars.tilesize, wp[1] * Vars.tilesize};
    }

    private float[] findEnemyTargetWorld(Team team, float fromX, float fromY) {
        float[] visible = ThreatMap.nearestVisibleThreat(team, fromX, fromY);
        if (visible != null) return visible;

        float bestDst2 = Float.MAX_VALUE;
        float bestX = 0f;
        float bestY = 0f;
        boolean found = false;

        if (Vars.state != null && Vars.state.teams != null) {
            for (TeamData td : Vars.state.teams.getActive()) {
                if (td == null || td.team == team || td.team == Team.derelict || td.cores == null) continue;
                for (CoreBuild c : td.cores) {
                    if (c == null || c.dead) continue;
                    float dx = c.x - fromX;
                    float dy = c.y - fromY;
                    float d2 = dx * dx + dy * dy;
                    if (d2 < bestDst2) {
                        bestDst2 = d2;
                        bestX = c.x;
                        bestY = c.y;
                        found = true;
                    }
                }
            }
        }

        if (!found && Vars.spawner != null && Vars.spawner.getSpawns() != null) {
            for (Tile sp : Vars.spawner.getSpawns()) {
                if (sp == null) continue;
                float sx = sp.worldx();
                float sy = sp.worldy();
                float dx = sx - fromX;
                float dy = sy - fromY;
                float d2 = dx * dx + dy * dy;
                if (d2 < bestDst2) {
                    bestDst2 = d2;
                    bestX = sx;
                    bestY = sy;
                    found = true;
                }
            }
        }

        return found ? new float[]{bestX, bestY} : null;
    }

    private FormationType chooseEscortFormation(
        Team team, List<Unit> units, float squadX, float squadY, float[] enemy
    ) {
        if (units == null || units.isEmpty()) return activeFormation;
        int tanks = 0;
        int mechs = 0;
        int flankers = 0;
        int airSiege = 0;
        int longRangeSiege = 0;

        for (Unit u : units) {
            UnitRole role = UnitClassifier.classify(u);
            switch (role) {
                case FRONT_TANK -> tanks++;
                case MECH_SUPPORT -> mechs++;
                case AIR_FLANKER -> flankers++;
                case AIR_SIEGE -> airSiege++;
                case NON_COMBAT -> {}
            }
            if (UnitClassifier.isSiegeLongRange(u.type)) {
                longRangeSiege++;
            }
        }

        int nearbyTurrets = 0;
        for (ThreatMap.TurretThreat t : cachedTurrets) {
            if (Mathf.dst(squadX, squadY, t.x(), t.y()) <= 580f
                || (enemy != null && Mathf.dst(enemy[0], enemy[1], t.x(), t.y()) <= 520f)) {
                nearbyTurrets++;
            }
        }

        int nearbyEnemyUnits = 0;
        if (Groups.unit != null) {
            for (Unit eu : Groups.unit) {
                if (eu == null || eu.dead || eu.team == Team.derelict || eu.team == team) continue;
                if (!FogHelper.isVisibleWorld(team, eu.x, eu.y)) continue;
                if (Mathf.dst(squadX, squadY, eu.x, eu.y) <= 480f) {
                    nearbyEnemyUnits++;
                }
            }
        }

        if (nearbyTurrets >= 1) {
            if (airSiege >= 1 || longRangeSiege >= Math.max(1, units.size() / 3)) {
                return FormationType.SIEGE_KITE;
            }
            if (mechs + flankers >= tanks || flankers >= 2) {
                return FormationType.FLANK_ENVELOPMENT;
            }
            return FormationType.WEDGE_BREACH;
        }

        if (nearbyEnemyUnits >= 2) {
            return FormationType.PATROL_INTERCEPT;
        }
        return FormationType.LINE_PHALANX;
    }

    private float[] chooseTacticalApproachPoint(
        List<Unit> units, float squadX, float squadY, float enemyX, float enemyY
    ) {
        if (cachedTurrets.isEmpty()) {
            return new float[]{enemyX, enemyY};
        }

        float distToEnemy = Mathf.dst(squadX, squadY, enemyX, enemyY);
        int directDanger = ThreatMap.routeDangerScore(cachedTurrets, squadX, squadY, enemyX, enemyY, 20f);
        if (distToEnemy > 760f && directDanger == 0) {
            return new float[]{enemyX, enemyY};
        }

        boolean hasGround = false;
        float maxRange = 160f;
        for (Unit u : units) {
            if (!u.isFlying()) hasGround = true;
            if (u.range() > maxRange) maxRange = u.range();
        }

        float baseR = switch (activeFormation) {
            case SIEGE_KITE -> Math.max(250f, Math.min(380f, maxRange - 12f));
            case FLANK_ENVELOPMENT -> 180f;
            case WEDGE_BREACH -> 130f;
            default -> 210f;
        };

        float baseAngle = Mathf.atan2(squadY - enemyY, squadX - enemyX);
        float[] angleOffsetsDeg = {0f, 35f, -35f, 65f, -65f, 95f, -95f};
        float[] radii = {baseR, baseR + 85f};

        List<float[]> candidates = new ArrayList<>();
        for (float r : radii) {
            for (float deg : angleOffsetsDeg) {
                float rad = baseAngle + deg * Mathf.degRad;
                candidates.add(new float[]{enemyX + Mathf.cos(rad) * r, enemyY + Mathf.sin(rad) * r});
            }
        }

        // Lateral bypass waypoints mid-way between squad and enemy to go around frontal turret lines
        if (distToEnemy > 240f) {
            float midX = squadX + (enemyX - squadX) * 0.45f;
            float midY = squadY + (enemyY - squadY) * 0.45f;
            float fwdAngle = Mathf.atan2(enemyY - squadY, enemyX - squadX);
            float perpX = -Mathf.sin(fwdAngle);
            float perpY = Mathf.cos(fwdAngle);
            for (float lat : new float[]{140f, -140f, 220f, -220f, 300f, -300f}) {
                candidates.add(new float[]{midX + perpX * lat, midY + perpY * lat});
            }
        }

        float maxW = Vars.world != null ? Vars.world.width() * Vars.tilesize - Vars.tilesize * 2f : 10000f;
        float maxH = Vars.world != null ? Vars.world.height() * Vars.tilesize - Vars.tilesize * 2f : 10000f;

        float bestX = enemyX;
        float bestY = enemyY;
        float bestScore = Float.MAX_VALUE;

        for (float[] cand : candidates) {
            float cx = Mathf.clamp(cand[0], Vars.tilesize * 2f, Math.max(Vars.tilesize * 2f, maxW));
            float cy = Mathf.clamp(cand[1], Vars.tilesize * 2f, Math.max(Vars.tilesize * 2f, maxH));

            if (hasGround && Vars.world != null) {
                int tx = Vars.world.toTile(cx);
                int ty = Vars.world.toTile(cy);
                if (!isPassableSlot(tx, ty, UnitRole.FRONT_TANK, false, 1)
                    && !isPassableSlot(tx, ty, UnitRole.FRONT_TANK, false, 0)) {
                    continue;
                }
            }

            int routeDanger = ThreatMap.routeDangerScore(cachedTurrets, squadX, squadY, cx, cy, 16f);
            int covering = ThreatMap.countCoveringTurrets(cachedTurrets, cx, cy);
            int midAttackCover = ThreatMap.countCoveringTurrets(cachedTurrets, (cx + enemyX) * 0.5f, (cy + enemyY) * 0.5f);
            float travelDist = Mathf.dst(squadX, squadY, cx, cy);
            float distAfter = Mathf.dst(cx, cy, enemyX, enemyY);

            float score = routeDanger * 16f + covering * 50f + midAttackCover * 20f
                + travelDist * 0.06f + distAfter * 0.04f;
            if (score < bestScore) {
                bestScore = score;
                bestX = cx;
                bestY = cy;
            }
        }

        return new float[]{bestX, bestY};
    }

    private void updateFacingIfShifted(float tx, float ty) {
        if (Float.isNaN(lastFacingThreatX) || Mathf.dst(tx, ty, lastFacingThreatX, lastFacingThreatY) > 48f) {
            lastFacingThreatX = tx;
            lastFacingThreatY = ty;
            activeFacingRad = Mathf.atan2(ty - currentAnchorY, tx - currentAnchorX);
        }
    }

    private float[] adjustGoalOutsideTurrets(Unit u, float goalX, float goalY) {
        if (cachedTurrets.isEmpty()) return new float[]{goalX, goalY};
        float adjX = goalX;
        float adjY = goalY;
        float unitRadius = u.hitSize * 0.5f;
        for (ThreatMap.TurretThreat t : cachedTurrets) {
            if (t.range() > 600f) continue;
            float safeRadius = t.range() + unitRadius + 24f;
            float dx = adjX - t.x();
            float dy = adjY - t.y();
            float d = Mathf.len(dx, dy);
            if (d < safeRadius) {
                if (d < 0.01f) {
                    dx = u.x - t.x();
                    dy = u.y - t.y();
                    d = Math.max(0.01f, Mathf.len(dx, dy));
                }
                adjX = t.x() + (dx / d) * safeRadius;
                adjY = t.y() + (dy / d) * safeRadius;
            }
        }
        return new float[]{adjX, adjY};
    }

    private void assignUnitController(Unit u) {
        if (u.isCommandable()) {
            if (u.controller() instanceof FormationUnitAI) {
                u.resetController();
            }
        } else {
            u.controller(new FormationUnitAI(this));
        }
    }

    /**
     * Finds the nearest active, safe RegenProjector and returns a passable staging point
     * just outside its 3x3 hitbox (within its healing aura). Returns null if none are active.
     */
    public float[] findNearestRepairPoint(Team team, float fromX, float fromY) {
        if (team == null || Vars.world == null || team.data() == null || team.data().buildings == null) return null;
        Building best = null;
        float bestDst2 = Float.MAX_VALUE;

        for (Building b : team.data().buildings) {
            if (b == null || b.dead || b.block != Blocks.regenProjector) continue;
            if (b.efficiency <= 0.05f) continue;
            boolean coveredByFrontTurret = false;
            for (ThreatMap.TurretThreat tt : cachedTurrets) {
                if (tt.range() > 600f) continue;
                if (Mathf.dst(b.x, b.y, tt.x(), tt.y()) <= tt.range() + 16f) {
                    coveredByFrontTurret = true;
                    break;
                }
            }
            if (coveredByFrontTurret) continue;
            float dx = b.x - fromX;
            float dy = b.y - fromY;
            float d2 = dx * dx + dy * dy;
            if (d2 < bestDst2) {
                bestDst2 = d2;
                best = b;
            }
        }

        if (best == null) return null;

        // Place target 3 tiles outside the 3x3 block center (24 px) toward the unit
        int bx = best.tileX();
        int by = best.tileY();
        int[] bestTile = findNearestPassableTile(bx + (fromX >= best.x ? 3 : -3), by + (fromY >= best.y ? 3 : -3), UnitRole.FRONT_TANK, false, 0);
        if (bestTile != null) {
            return new float[]{bestTile[0] * Vars.tilesize, bestTile[1] * Vars.tilesize};
        }
        return new float[]{best.x + 24f, best.y};
    }

    private void updatePatrolInterceptAnchor(Team team) {
        float[] threat = ThreatMap.nearestVisibleThreat(team, baseAnchorX, baseAnchorY);
        if (threat != null) {
            float dst = Mathf.dst(baseAnchorX, baseAnchorY, threat[0], threat[1]);
            activeFacingRad = Mathf.atan2(threat[1] - baseAnchorY, threat[0] - baseAnchorX);
            if (dst <= 240f) {
                float shift = Math.min(80f, Math.max(0f, dst - 64f));
                currentAnchorX = baseAnchorX + Mathf.cos(activeFacingRad) * shift;
                currentAnchorY = baseAnchorY + Mathf.sin(activeFacingRad) * shift;
                return;
            }
        }
        currentAnchorX = baseAnchorX;
        currentAnchorY = baseAnchorY;
    }

    private float computeFacing(Team team, float targetX, float targetY) {
        float[] threat = ThreatMap.nearestVisibleThreat(team, targetX, targetY);
        if (threat != null && Mathf.dst(targetX, targetY, threat[0], threat[1]) <= 520f) {
            return Mathf.atan2(threat[1] - targetY, threat[0] - targetX);
        }
        CoreBuild core = team != null ? team.core() : null;
        if (core != null && Mathf.dst(core.x, core.y, targetX, targetY) > 16f) {
            return Mathf.atan2(targetY - core.y, targetX - core.x);
        }
        return 0f;
    }

    private boolean isFogAhead(Team team, float x, float y, float facingRad) {
        if (!FogHelper.isFogEnabled()) return false;
        float checkX = x + Mathf.cos(facingRad) * 80f;
        float checkY = y + Mathf.sin(facingRad) * 80f;
        return !FogHelper.isDiscoveredWorld(team, checkX, checkY);
    }

    private List<FormationGeometry.UnitSpec> toSpecs(List<Unit> units) {
        List<FormationGeometry.UnitSpec> specs = new ArrayList<>(units.size());
        for (Unit u : units) {
            UnitRole role = UnitClassifier.classify(u);
            if (!role.isCombat()) continue;
            specs.add(new FormationGeometry.UnitSpec(
                u.id, role, UnitClassifier.tierOf(u.type), u.hitSize, u.range()
            ));
        }
        return specs;
    }

    private Map<Integer, FormationGeometry.SlotTarget> snapSlotsToWorld(
        List<Unit> units,
        Map<Integer, FormationGeometry.SlotTarget> raw
    ) {
        if (Vars.world == null) return raw;
        Map<Integer, Unit> byId = new HashMap<>(units.size());
        for (Unit u : units) byId.put(u.id, u);

        Map<Integer, FormationGeometry.SlotTarget> snapped = new HashMap<>(raw.size());
        float maxW = Vars.world.width() * Vars.tilesize - Vars.tilesize;
        float maxH = Vars.world.height() * Vars.tilesize - Vars.tilesize;

        for (Map.Entry<Integer, FormationGeometry.SlotTarget> entry : raw.entrySet()) {
            FormationGeometry.SlotTarget slot = entry.getValue();
            float wx = Mathf.clamp(slot.x(), Vars.tilesize, Math.max(Vars.tilesize, maxW));
            float wy = Mathf.clamp(slot.y(), Vars.tilesize, Math.max(Vars.tilesize, maxH));

            Unit u = byId.get(entry.getKey());
            if (u != null && !u.isFlying()) {
                int tx = Vars.world.toTile(wx);
                int ty = Vars.world.toTile(wy);
                Tile tile = Vars.world.tile(tx, ty);
                boolean hovering = u.type != null && u.type.hovering;
                int clearance = u.hitSize > 10f ? 1 : 0;
                if (!isPassableSlot(tx, ty, slot.role(), hovering, clearance)) {
                    int[] free = findNearestPassableTile(tx, ty, slot.role(), hovering, clearance);
                    if (free == null && clearance > 0) {
                        free = findNearestPassableTile(tx, ty, slot.role(), hovering, 0);
                    }
                    if (free != null) {
                        wx = free[0] * Vars.tilesize;
                        wy = free[1] * Vars.tilesize;
                    }
                }
            }
            snapped.put(entry.getKey(), new FormationGeometry.SlotTarget(wx, wy, slot.role(), slot.vanguardScout()));
        }
        return snapped;
    }

    private boolean isPassableSlot(int cx, int cy, UnitRole role, boolean hovering, int clearance) {
        for (int dx = -clearance; dx <= clearance; dx++) {
            for (int dy = -clearance; dy <= clearance; dy++) {
                if (!FormationUnitAI.isPassableTile(Vars.world.tile(cx + dx, cy + dy), role, false, hovering)) {
                    return false;
                }
            }
        }
        return true;
    }

    private int[] findNearestPassableTile(int cx, int cy, UnitRole role, boolean hovering, int clearance) {
        return findNearestPassableTile(cx, cy, role, hovering, clearance, 20);
    }

    private int[] findNearestPassableTile(int cx, int cy, UnitRole role, boolean hovering, int clearance, int maxRadius) {
        for (int r = 1; r <= maxRadius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    if (Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    if (isPassableSlot(cx + dx, cy + dy, role, hovering, clearance)) {
                        return new int[]{cx + dx, cy + dy};
                    }
                }
            }
        }
        return null;
    }

    /** Finds a fog-discovered chokepoint between the nearest threat and team core. */
    public float[] findNearestChokepointWorld(Team team) {
        if (team == null || Vars.world == null) return null;
        CoreBuild core = team.core();
        if (core == null) return null;

        float[] threat = ThreatMap.nearestVisibleThreat(team, core.x, core.y);
        if (threat == null) return null;

        int sx = Vars.world.toTile(threat[0]);
        int sy = Vars.world.toTile(threat[1]);
        int gx = core.tileX();
        int gy = core.tileY();

        int w = Vars.world.width();
        int h = Vars.world.height();
        boolean[][] blocked = new boolean[w][h];
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                Tile t = Vars.world.tile(x, y);
                blocked[x][y] = t == null || t.solid() || !FogHelper.isDiscovered(team, x, y);
            }
        }
        if (sx >= 0 && sx < w && sy >= 0 && sy < h) blocked[sx][sy] = false;
        blocked[gx][gy] = false;

        List<int[]> path = GridPathfinder.findGridPath(w, h, blocked, null, sx, sy, gx, gy);
        if (path.size() < 10) {
            return new float[]{(core.x + threat[0]) * 0.5f, (core.y + threat[1]) * 0.5f};
        }

        int bestX = path.get(path.size() / 2)[0];
        int bestY = path.get(path.size() / 2)[1];
        int maxWallNeighbors = -1;
        for (int i = 5; i < path.size() - 6; i++) {
            int px = path.get(i)[0];
            int py = path.get(i)[1];
            int wallNeighbors = 0;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    Tile t = Vars.world.tile(px + dx, py + dy);
                    if (t == null || t.solid()) wallNeighbors++;
                }
            }
            if (wallNeighbors > maxWallNeighbors) {
                maxWallNeighbors = wallNeighbors;
                bestX = px;
                bestY = py;
            }
        }

        return new float[]{bestX * Vars.tilesize, bestY * Vars.tilesize};
    }
}
