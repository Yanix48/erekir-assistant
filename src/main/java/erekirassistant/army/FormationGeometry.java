package erekirassistant.army;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure geometric slot calculator for Erekir unit formations.
 * Local coordinates: +forward points along facingRad, +right is perpendicular to the right.
 */
public final class FormationGeometry {
    private static final float TILE_PX = 8f;

    public record UnitSpec(int id, UnitRole role, int tier, float hitSize, float weaponRange) {}

    public record SlotTarget(float x, float y, UnitRole role, boolean vanguardScout) {}

    private FormationGeometry() {}

    public static Map<Integer, SlotTarget> computeSlots(
        FormationType formation,
        float anchorX,
        float anchorY,
        float facingRad,
        boolean fogAhead,
        List<UnitSpec> units
    ) {
        Map<Integer, SlotTarget> result = new LinkedHashMap<>();
        if (units == null || units.isEmpty()) return result;

        List<UnitSpec> tanks = new ArrayList<>();
        List<UnitSpec> mechs = new ArrayList<>();
        List<UnitSpec> airFlankers = new ArrayList<>();
        List<UnitSpec> airSiege = new ArrayList<>();

        for (UnitSpec u : units) {
            switch (u.role()) {
                case FRONT_TANK -> tanks.add(u);
                case MECH_SUPPORT -> mechs.add(u);
                case AIR_FLANKER -> airFlankers.add(u);
                case AIR_SIEGE -> airSiege.add(u);
                case NON_COMBAT -> {}
            }
        }

        // Higher-tier units take priority positions (center/apex)
        Comparator<UnitSpec> byTierDesc = Comparator.comparingInt(UnitSpec::tier).reversed()
            .thenComparingInt(UnitSpec::id);
        tanks.sort(byTierDesc);
        mechs.sort(byTierDesc);
        airFlankers.sort(byTierDesc);
        airSiege.sort(byTierDesc);

        // If fog is ahead of the target, promote up to 2 air flankers to vanguard scouts
        List<UnitSpec> scouts = new ArrayList<>();
        if (fogAhead && !airFlankers.isEmpty()) {
            int count = Math.min(2, airFlankers.size());
            for (int i = 0; i < count; i++) {
                scouts.add(airFlankers.remove(0));
            }
        }

        float fx = (float) Math.cos(facingRad);
        float fy = (float) Math.sin(facingRad);
        float rx = (float) Math.sin(facingRad);
        float ry = (float) -Math.cos(facingRad);

        switch (formation) {
            case LINE_PHALANX -> layoutLinePhalanx(anchorX, anchorY, fx, fy, rx, ry, tanks, mechs, airFlankers, airSiege, result);
            case WEDGE_BREACH -> layoutWedgeBreach(anchorX, anchorY, fx, fy, rx, ry, tanks, mechs, airFlankers, airSiege, result);
            case FLANK_ENVELOPMENT -> layoutFlankEnvelopment(anchorX, anchorY, fx, fy, rx, ry, tanks, mechs, airFlankers, airSiege, result);
            case SIEGE_KITE -> layoutSiegeKite(anchorX, anchorY, fx, fy, rx, ry, tanks, mechs, airFlankers, airSiege, result);
            case PATROL_INTERCEPT -> layoutPatrolIntercept(anchorX, anchorY, fx, fy, rx, ry, tanks, mechs, airFlankers, airSiege, result);
        }

        // Place vanguard scouts ahead of the main formation
        for (int i = 0; i < scouts.size(); i++) {
            UnitSpec scout = scouts.get(i);
            float lateral = scouts.size() == 1 ? 0f : (i == 0 ? -3.5f * TILE_PX : 3.5f * TILE_PX);
            float forward = 8.5f * TILE_PX;
            putSlot(result, scout.id(), anchorX, anchorY, fx, fy, rx, ry, forward, lateral, scout.role(), true);
        }

        return result;
    }

    private static void layoutLinePhalanx(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> tanks, List<UnitSpec> mechs, List<UnitSpec> flankers, List<UnitSpec> siege,
        Map<Integer, SlotTarget> out
    ) {
        placeRow(ax, ay, fx, fy, rx, ry, tanks, 2.5f * TILE_PX, 3.2f * TILE_PX, 6, out);
        placeRow(ax, ay, fx, fy, rx, ry, mechs, -3.5f * TILE_PX, 3.0f * TILE_PX, 7, out);

        // Air flankers guard left & right wings
        float wingBase = Math.max(8.5f * TILE_PX, (Math.max(tanks.size(), mechs.size()) * 1.7f) * TILE_PX);
        for (int i = 0; i < flankers.size(); i++) {
            UnitSpec u = flankers.get(i);
            int side = (i % 2 == 0) ? -1 : 1;
            int rank = i / 2;
            float lateral = side * (wingBase + rank * 2.8f * TILE_PX);
            float forward = -1.0f * TILE_PX - rank * 2.0f * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        placeRow(ax, ay, fx, fy, rx, ry, siege, -9.0f * TILE_PX, 4.0f * TILE_PX, 5, out);
    }

    private static void layoutWedgeBreach(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> tanks, List<UnitSpec> mechs, List<UnitSpec> flankers, List<UnitSpec> siege,
        Map<Integer, SlotTarget> out
    ) {
        // Tanks form a sharp V-wedge: index 0 at apex, then alternating left/right back
        for (int i = 0; i < tanks.size(); i++) {
            UnitSpec u = tanks.get(i);
            if (i == 0) {
                putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, 5.5f * TILE_PX, 0f, u.role(), false);
            } else {
                int pair = (i + 1) / 2;
                int side = (i % 2 == 1) ? -1 : 1;
                float forward = (5.5f - pair * 2.6f) * TILE_PX;
                float lateral = side * pair * 2.8f * TILE_PX;
                putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
            }
        }

        // Mechs form second V-layer inside/behind the tank wedge
        for (int i = 0; i < mechs.size(); i++) {
            UnitSpec u = mechs.get(i);
            int pair = i / 2 + 1;
            int side = (i % 2 == 0) ? -1 : 1;
            float forward = (1.5f - pair * 2.5f) * TILE_PX;
            float lateral = side * (pair * 2.5f) * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        // Fast air flankers trail outer wings to exploit breaches
        for (int i = 0; i < flankers.size(); i++) {
            UnitSpec u = flankers.get(i);
            int pair = i / 2 + 1;
            int side = (i % 2 == 0) ? -1 : 1;
            float forward = (-2.0f - pair * 2.2f) * TILE_PX;
            float lateral = side * (5.5f + pair * 3.0f) * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        placeRow(ax, ay, fx, fy, rx, ry, siege, -9.5f * TILE_PX, 4.0f * TILE_PX, 5, out);
    }

    private static void layoutFlankEnvelopment(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> tanks, List<UnitSpec> mechs, List<UnitSpec> flankers, List<UnitSpec> siege,
        Map<Integer, SlotTarget> out
    ) {
        // Tanks hold the center front to pin enemy turrets
        placeRow(ax, ay, fx, fy, rx, ry, tanks, 2.0f * TILE_PX, 3.2f * TILE_PX, 5, out);

        // Mechs split into left/right flanking columns (can walk over thin walls)
        for (int i = 0; i < mechs.size(); i++) {
            UnitSpec u = mechs.get(i);
            int side = (i % 2 == 0) ? -1 : 1;
            int rank = i / 2;
            float lateral = side * (9.5f + (rank % 2) * 2.5f) * TILE_PX;
            float forward = (3.0f - (rank / 2) * 2.8f) * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        // Air flankers sweep wide on outer flanks
        for (int i = 0; i < flankers.size(); i++) {
            UnitSpec u = flankers.get(i);
            int side = (i % 2 == 0) ? -1 : 1;
            int rank = i / 2;
            float lateral = side * (14.5f + (rank % 2) * 2.5f) * TILE_PX;
            float forward = (4.5f - (rank / 2) * 2.8f) * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        placeRow(ax, ay, fx, fy, rx, ry, siege, -8.5f * TILE_PX, 4.0f * TILE_PX, 5, out);
    }

    private static void layoutSiegeKite(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> tanks, List<UnitSpec> mechs, List<UnitSpec> flankers, List<UnitSpec> siege,
        Map<Integer, SlotTarget> out
    ) {
        // Tanks form a protective screen ahead of siege units
        placeArc(ax, ay, fx, fy, rx, ry, tanks, 1.0f * TILE_PX, 3.4f * TILE_PX, 0.35f, out);

        // Long-range mechs (Collaris/Tecta/Anthicus) & air siege form wide concave firing arc
        List<UnitSpec> siegeLine = new ArrayList<>();
        siegeLine.addAll(mechs);
        siegeLine.addAll(siege);
        placeArc(ax, ay, fx, fy, rx, ry, siegeLine, -6.5f * TILE_PX, 3.8f * TILE_PX, 0.45f, out);

        // Air flankers screen the flanks against enemy air/flankers
        for (int i = 0; i < flankers.size(); i++) {
            UnitSpec u = flankers.get(i);
            int side = (i % 2 == 0) ? -1 : 1;
            int rank = i / 2;
            float lateral = side * (10.0f + rank * 2.8f) * TILE_PX;
            float forward = -2.0f * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }
    }

    private static void layoutPatrolIntercept(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> tanks, List<UnitSpec> mechs, List<UnitSpec> flankers, List<UnitSpec> siege,
        Map<Integer, SlotTarget> out
    ) {
        // Convex crescent facing threat
        placeArc(ax, ay, fx, fy, rx, ry, tanks, 3.0f * TILE_PX, 3.3f * TILE_PX, -0.4f, out);
        placeArc(ax, ay, fx, fy, rx, ry, mechs, -2.5f * TILE_PX, 3.2f * TILE_PX, -0.3f, out);

        for (int i = 0; i < flankers.size(); i++) {
            UnitSpec u = flankers.get(i);
            int side = (i % 2 == 0) ? -1 : 1;
            int rank = i / 2;
            float lateral = side * (7.5f + rank * 2.8f) * TILE_PX;
            float forward = -1.5f * TILE_PX;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }

        placeRow(ax, ay, fx, fy, rx, ry, siege, -7.5f * TILE_PX, 4.0f * TILE_PX, 5, out);
    }

    private static void placeRow(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> list, float startForward, float spacing, int maxPerRow,
        Map<Integer, SlotTarget> out
    ) {
        if (list.isEmpty()) return;
        for (int i = 0; i < list.size(); i++) {
            UnitSpec u = list.get(i);
            int row = i / maxPerRow;
            int col = i % maxPerRow;
            int inThisRow = Math.min(maxPerRow, list.size() - row * maxPerRow);
            float centerOffset = (inThisRow - 1) * 0.5f;
            float lateral = (col - centerOffset) * spacing;
            float forward = startForward - row * spacing;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }
    }

    private static void placeArc(
        float ax, float ay, float fx, float fy, float rx, float ry,
        List<UnitSpec> list, float baseForward, float spacing, float curveFactor,
        Map<Integer, SlotTarget> out
    ) {
        if (list.isEmpty()) return;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            UnitSpec u = list.get(i);
            float norm;
            if (n % 2 == 1) {
                if (i == 0) {
                    norm = 0f;
                } else {
                    int k = (i + 1) / 2;
                    norm = (i % 2 == 1 ? -1f : 1f) * k;
                }
            } else {
                int k = i / 2;
                norm = (i % 2 == 0 ? -1f : 1f) * (k + 0.5f);
            }
            float lateral = norm * spacing;
            // curveFactor > 0 bends wings forward (concave), < 0 bends wings back (convex)
            float forward = baseForward + (norm * norm) * curveFactor * TILE_PX * 0.35f;
            putSlot(out, u.id(), ax, ay, fx, fy, rx, ry, forward, lateral, u.role(), false);
        }
    }

    private static void putSlot(
        Map<Integer, SlotTarget> out,
        int id,
        float ax, float ay,
        float fx, float fy,
        float rx, float ry,
        float forward, float lateral,
        UnitRole role,
        boolean vanguardScout
    ) {
        float wx = ax + forward * fx + lateral * rx;
        float wy = ay + forward * fy + lateral * ry;
        out.put(id, new SlotTarget(wx, wy, role, vanguardScout));
    }
}
