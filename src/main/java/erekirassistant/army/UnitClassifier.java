package erekirassistant.army;

import mindustry.content.UnitTypes;
import mindustry.gen.Unit;
import mindustry.type.UnitType;

/** Classifies Erekir units into tactical roles, tiers, and anti-air capabilities. */
public final class UnitClassifier {
    private UnitClassifier() {}

    public static UnitRole classify(Unit unit) {
        if (unit == null || unit.type == null) return UnitRole.NON_COMBAT;
        if (!unit.type.playerControllable) {
            return UnitRole.NON_COMBAT;
        }
        return classifyType(unit.type);
    }

    public static UnitRole classifyType(UnitType type) {
        if (type == null || !type.playerControllable) return UnitRole.NON_COMBAT;

        String name = type.name;
        if ("erekir-assistant".equals(name)) return UnitRole.NON_COMBAT;
        if (type == UnitTypes.evoke || type == UnitTypes.incite || type == UnitTypes.emanate) {
            return UnitRole.NON_COMBAT;
        }

        if (type == UnitTypes.stell || type == UnitTypes.locus || type == UnitTypes.precept
            || type == UnitTypes.vanquish || type == UnitTypes.conquer || type == UnitTypes.elude) {
            return UnitRole.FRONT_TANK;
        }

        if (type == UnitTypes.merui || type == UnitTypes.cleroi || type == UnitTypes.anthicus
            || type == UnitTypes.tecta || type == UnitTypes.collaris) {
            return UnitRole.MECH_SUPPORT;
        }

        if (type == UnitTypes.avert || type == UnitTypes.obviate) {
            return UnitRole.AIR_FLANKER;
        }

        if (type == UnitTypes.quell || type == UnitTypes.disrupt) {
            return UnitRole.AIR_SIEGE;
        }

        // Fallback heuristics for modded or custom Erekir-like units
        if (type.flying) return UnitRole.AIR_FLANKER;
        if (type.hovering) return UnitRole.FRONT_TANK;
        if (type.legCount > 0) return UnitRole.MECH_SUPPORT;
        if (type.canAttack) return UnitRole.FRONT_TANK;
        return UnitRole.NON_COMBAT;
    }

    public static int tierOf(UnitType type) {
        if (type == null) return 1;
        if (type == UnitTypes.stell || type == UnitTypes.merui || type == UnitTypes.elude) return 1;
        if (type == UnitTypes.locus || type == UnitTypes.cleroi || type == UnitTypes.avert) return 2;
        if (type == UnitTypes.precept || type == UnitTypes.anthicus || type == UnitTypes.obviate) return 3;
        if (type == UnitTypes.vanquish || type == UnitTypes.tecta || type == UnitTypes.quell) return 4;
        if (type == UnitTypes.conquer || type == UnitTypes.collaris || type == UnitTypes.disrupt) return 5;
        return 1;
    }

    public static boolean isAntiAirSpecialist(UnitType type) {
        return type == UnitTypes.avert || type == UnitTypes.obviate;
    }

    public static boolean isSiegeLongRange(UnitType type) {
        return type == UnitTypes.anthicus || type == UnitTypes.tecta || type == UnitTypes.collaris
            || type == UnitTypes.quell || type == UnitTypes.disrupt;
    }
}
