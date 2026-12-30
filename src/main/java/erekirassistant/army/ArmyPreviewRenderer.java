package erekirassistant.army;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;

import java.util.List;
import java.util.Map;

/** Renders army formation previews, discovered enemy turret threat zones, and active formation slots. */
public final class ArmyPreviewRenderer {
    private final ArmyCommander commander;

    public ArmyPreviewRenderer(ArmyCommander commander) {
        this.commander = commander;
    }

    public void draw() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null) return;

        ArmyCommander.ArmyPreview preview = commander.activePreview();
        if (preview != null) {
            drawTurretThreats(preview.visibleTurrets());
            drawFormationOverlay(
                preview.anchorX(), preview.anchorY(), preview.facingRad(), preview.slots(), 0.9f
            );
            return;
        }

        if (commander.isActive()) {
            drawFormationOverlay(
                commander.currentAnchorX(),
                commander.currentAnchorY(),
                commander.activeFacingRad(),
                commander.currentSlots(),
                0.42f
            );
            if (commander.hasDirectTarget()) {
                Draw.z(Layer.overlayUI);
                Draw.color(Pal.heal, 0.75f);
                Lines.stroke(1.6f);
                Lines.dashLine(
                    commander.currentAnchorX(), commander.currentAnchorY(),
                    commander.directTargetX(), commander.directTargetY(), 16
                );
                Lines.circle(commander.directTargetX(), commander.directTargetY(), 12f);
                Draw.reset();
            }
        }
    }

    private void drawTurretThreats(List<ThreatMap.TurretThreat> turrets) {
        if (turrets == null || turrets.isEmpty()) return;
        Draw.z(Layer.overlayUI);
        for (ThreatMap.TurretThreat t : turrets) {
            Draw.color(Pal.remove, 0.08f);
            Fill.circle(t.x(), t.y(), t.range());
            Draw.color(Pal.remove, 0.55f);
            Lines.stroke(1.2f);
            Lines.dashCircle(t.x(), t.y(), t.range());
        }
        Draw.reset();
    }

    private void drawFormationOverlay(
        float anchorX,
        float anchorY,
        float facingRad,
        Map<Integer, FormationGeometry.SlotTarget> slots,
        float alpha
    ) {
        Draw.z(Layer.overlayUI);

        // Anchor & front direction arrow
        Draw.color(Pal.accent, alpha);
        Lines.stroke(1.5f);
        Lines.circle(anchorX, anchorY, 10f);

        float tipX = anchorX + Mathf.cos(facingRad) * 34f;
        float tipY = anchorY + Mathf.sin(facingRad) * 34f;
        Lines.line(anchorX, anchorY, tipX, tipY);
        float leftAngle = facingRad + 2.5f;
        float rightAngle = facingRad - 2.5f;
        Lines.line(tipX, tipY, tipX + Mathf.cos(leftAngle) * 8f, tipY + Mathf.sin(leftAngle) * 8f);
        Lines.line(tipX, tipY, tipX + Mathf.cos(rightAngle) * 8f, tipY + Mathf.sin(rightAngle) * 8f);

        // Individual unit slots
        if (slots != null) {
            for (FormationGeometry.SlotTarget slot : slots.values()) {
                Color c = slot.role().color;
                Draw.color(c, alpha * 0.25f);
                Fill.circle(slot.x(), slot.y(), slot.vanguardScout() ? 7f : 6f);
                Draw.color(c, alpha);
                Lines.stroke(slot.vanguardScout() ? 1.8f : 1.2f);
                if (slot.vanguardScout()) {
                    Lines.poly(slot.x(), slot.y(), 4, 9f, Mathf.radDeg * facingRad);
                } else {
                    Lines.circle(slot.x(), slot.y(), 6f);
                }
            }
        }

        Draw.reset();
    }
}
