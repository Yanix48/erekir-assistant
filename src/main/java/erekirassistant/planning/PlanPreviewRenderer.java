package erekirassistant.planning;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.util.Time;
import erekirassistant.bot.AssistantBot;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.Turret;

import java.util.ArrayList;
import java.util.List;

/** Renders the bot tech-halo, active target guide, category-coded plan footprints, bridge links, and turret ranges. */
public final class PlanPreviewRenderer {
    private static final Color COLOR_DUCT = Color.valueOf("50e3c2");
    private static final Color COLOR_LIQUID = Color.valueOf("4fc3f7");
    private static final Color COLOR_POWER = Color.valueOf("ffd54f");

    public record BridgeLink(int fromX, int fromY, int toX, int toY, boolean isLiquid, boolean valid) {}

    /** Computes directional bridge-to-bridge links across planned steps (range 1..4). */
    public static List<BridgeLink> computeBridgeLinks(List<PlanStep> steps) {
        if (steps == null || steps.isEmpty()) return List.of();
        List<BridgeLink> links = new ArrayList<>();
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        for (int i = 0; i < steps.size(); i++) {
            PlanStep src = steps.get(i);
            if (src == null) continue;
            boolean isItemBridge = "duct-bridge".equals(src.blockName());
            boolean isLiqBridge = "reinforced-bridge-conduit".equals(src.blockName());
            if (!isItemBridge && !isLiqBridge) continue;
            int dir = src.rotation() & 3;
            for (int dist = 1; dist <= 4; dist++) {
                int tx = src.x() + dx[dir] * dist;
                int ty = src.y() + dy[dir] * dist;
                for (int j = 0; j < steps.size(); j++) {
                    if (i == j) continue;
                    PlanStep dst = steps.get(j);
                    if (dst != null && dst.x() == tx && dst.y() == ty
                        && src.blockName().equals(dst.blockName())) {
                        boolean opposing = (dst.rotation() & 3) == ((dir + 2) & 3);
                        if (!(opposing && j < i)) {
                            links.add(new BridgeLink(src.x(), src.y(), dst.x(), dst.y(), isLiqBridge, !opposing));
                        }
                        dist = 5; // stop scanning after first bridge hit
                        break;
                    }
                }
            }
        }
        return links;
    }

    private final AssistantBot bot;
    private final PlanExecutor executor;
    private AssistantPlan previewPlan;
    private Runnable previewConfirm;

    public PlanPreviewRenderer(AssistantBot bot, PlanExecutor executor) {
        this.bot = bot;
        this.executor = executor;
    }

    public void setPreviewPlan(AssistantPlan plan) {
        setPreviewPlan(plan, null);
    }

    public void setPreviewPlan(AssistantPlan plan, Runnable onConfirm) {
        this.previewPlan = plan;
        this.previewConfirm = onConfirm;
    }

    public AssistantPlan previewPlan() {
        return previewPlan;
    }

    public Runnable previewConfirm() {
        return previewConfirm;
    }

    public Runnable consumePreviewConfirm() {
        Runnable cb = previewConfirm;
        previewConfirm = null;
        return cb;
    }

    public void clearPreview() {
        this.previewPlan = null;
        this.previewConfirm = null;
    }

    public void draw() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;

        drawBotIndicator();

        if (previewPlan != null) {
            drawSteps(previewPlan.steps(), 0);
        } else if (executor.isRunning()) {
            drawSteps(executor.executionQueueSnapshot(), executor.stepIndex());
        }
    }

    private void drawBotIndicator() {
        Unit unit = bot.unit();
        if (unit == null || !unit.isAdded()) return;

        Draw.z(Layer.overlayUI);
        Color ring = executor.isDangerRetreating()
            ? Pal.remove
            : (executor.isPaused() ? Color.gold : (executor.isRunning() ? Pal.heal : Pal.accent));

        float pulse = Mathf.absin(Time.time, 8f, 1.5f);
        float radius = unit.hitSize + 4.5f + pulse;

        Lines.stroke(1.3f, ring);
        Lines.circle(unit.x, unit.y, radius);

        float spin = (Time.time * 1.1f) % 360f;
        Draw.color(ring, 0.72f);
        Lines.stroke(1.6f);
        for (int i = 0; i < 4; i++) {
            Lines.arc(unit.x, unit.y, radius + 3.5f, 0.14f, spin + i * 90f);
        }

        if (executor.isRunning() && !executor.isDangerRetreating()) {
            Tile target = executor.currentTargetTile();
            PlanStep cur = executor.currentStep();
            Block b = cur != null ? cur.resolveBlock() : null;
            if (target != null && b != null) {
                float tx = target.worldx() + b.offset;
                float ty = target.worldy() + b.offset;
                Draw.color(Pal.heal, 0.45f);
                Lines.stroke(1.2f);
                Lines.dashLine(unit.x, unit.y, tx, ty, Math.max(4, (int) (unit.dst(tx, ty) / 10f)));
                float half = b.size * Vars.tilesize * 0.5f + 2f + pulse * 0.6f;
                Draw.color(Pal.heal, 0.85f);
                Lines.rect(tx - half, ty - half, half * 2f, half * 2f);
            }
        }

        Draw.reset();
    }

    private void drawSteps(List<PlanStep> steps, int fromIndex) {
        if (steps == null || fromIndex >= steps.size()) return;
        Draw.z(Layer.plans);
        Unit botUnit = bot.unit();

        for (BridgeLink link : computeBridgeLinks(steps.subList(fromIndex, steps.size()))) {
            float fx = link.fromX() * Vars.tilesize;
            float fy = link.fromY() * Vars.tilesize;
            float tx = link.toX() * Vars.tilesize;
            float ty = link.toY() * Vars.tilesize;
            double distTiles = Math.hypot(link.toX() - link.fromX(), link.toY() - link.fromY());
            Draw.color(link.valid() ? (link.isLiquid() ? COLOR_LIQUID : COLOR_DUCT) : Pal.remove, 0.85f);
            Lines.stroke(2.0f);
            Lines.dashLine(fx, fy, tx, ty, Math.max(3, (int) (distTiles * 2f)));
        }

        float prevX = Float.NaN;
        float prevY = Float.NaN;
        Block prevBlockObj = null;

        for (int i = fromIndex; i < steps.size(); i++) {
            PlanStep step = steps.get(i);
            Block block = step.resolveBlock();
            if (block == null) continue;

            float wx = step.x() * Vars.tilesize + block.offset;
            float wy = step.y() * Vars.tilesize + block.offset;
            float sizePx = block.size * Vars.tilesize;

            // Draw consecutive route line for non-bridge blocks (bridges use computeBridgeLinks)
            if (!Float.isNaN(prevX) && prevBlockObj != null
                && !isDuctBridge(block) && !isLiquidBridge(block)) {
                double distTiles = Math.hypot(wx - prevX, wy - prevY) / Vars.tilesize;
                if (block == prevBlockObj && distTiles <= 10.0) {
                    Draw.color(categoryColor(block), 0.32f);
                    Lines.stroke(1.2f);
                    Lines.line(prevX, prevY, wx, wy);
                }
            }
            prevX = wx;
            prevY = wy;
            prevBlockObj = block;

            if (Vars.world == null || Vars.player == null || Vars.player.team() == null) continue;
            boolean valid = Build.validPlace(block, Vars.player.team(), step.x(), step.y(), step.rotation());
            boolean unitOverlapOnly = !valid && Build.validPlaceIgnoreUnits(
                block, Vars.player.team(), step.x(), step.y(), step.rotation(), true, true);
            boolean affordable = botUnit == null || PlanExecutor.canTeamAfford(block, botUnit);

            Color statusColor;
            if (valid && affordable) {
                statusColor = categoryColor(block);
            } else if (unitOverlapOnly || (valid && !affordable)) {
                statusColor = Color.gold;
            } else {
                statusColor = Pal.remove;
            }

            Draw.color(statusColor, 0.24f);
            Fill.rect(wx, wy, sizePx, sizePx);

            Draw.color(statusColor, 0.88f);
            Lines.stroke(1.4f);
            Lines.rect(wx - sizePx / 2f, wy - sizePx / 2f, sizePx, sizePx);

            Draw.color(1f, 1f, 1f, 0.70f);
            Draw.rect(block.fullIcon, wx, wy, block.rotate ? step.rotation() * 90f : 0f);

            // Directional flow arrow on conveyors & conduits
            if (block.rotate && (isItemTransport(block) || isLiquidTransport(block))) {
                drawDirectionArrow(wx, wy, step.rotation(), statusColor);
            }

            // Turret range preview circle
            if (block instanceof Turret turret) {
                Draw.color(Pal.accent, 0.22f);
                Lines.stroke(1.1f);
                Lines.dashCircle(wx, wy, turret.range);
            }
        }

        Draw.reset();
    }

    private static void drawDirectionArrow(float wx, float wy, int rot, Color color) {
        float angle = (rot & 3) * 90f;
        float r = Vars.tilesize * 0.26f;
        float cos = Mathf.cosDeg(angle);
        float sin = Mathf.sinDeg(angle);
        float tipX = wx + cos * r;
        float tipY = wy + sin * r;
        float backX = wx - cos * (r * 0.6f);
        float backY = wy - sin * (r * 0.6f);
        float perpX = -sin * (r * 0.55f);
        float perpY = cos * (r * 0.55f);

        Draw.color(color, 0.92f);
        Lines.stroke(1.3f);
        Lines.line(backX + perpX, backY + perpY, tipX, tipY);
        Lines.line(backX - perpX, backY - perpY, tipX, tipY);
    }

    private static Color categoryColor(Block block) {
        if (isItemTransport(block)) return COLOR_DUCT;
        if (isLiquidTransport(block)) return COLOR_LIQUID;
        if (isPowerBlock(block)) return COLOR_POWER;
        return Pal.accent;
    }

    private static boolean isItemTransport(Block b) {
        return b == Blocks.duct
            || b == Blocks.ductRouter
            || b == Blocks.ductBridge
            || b == Blocks.overflowDuct
            || b == Blocks.underflowDuct
            || b == Blocks.ductUnloader
            || b == Blocks.surgeConveyor
            || b == Blocks.surgeRouter;
    }

    private static boolean isDuctBridge(Block b) {
        return b == Blocks.ductBridge;
    }

    private static boolean isLiquidBridge(Block b) {
        return b == Blocks.reinforcedBridgeConduit;
    }

    private static boolean isLiquidTransport(Block b) {
        return b == Blocks.reinforcedConduit
            || b == Blocks.reinforcedLiquidRouter
            || b == Blocks.reinforcedLiquidJunction
            || b == Blocks.reinforcedBridgeConduit
            || b == Blocks.reinforcedPump;
    }

    private static boolean isPowerBlock(Block b) {
        return b == Blocks.beamNode
            || b == Blocks.beamTower
            || b == Blocks.turbineCondenser
            || b == Blocks.chemicalCombustionChamber
            || b == Blocks.pyrolysisGenerator
            || b == Blocks.fluxReactor
            || b == Blocks.neoplasiaReactor;
    }
}
