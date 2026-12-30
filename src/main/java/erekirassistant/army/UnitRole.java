package erekirassistant.army;

import arc.graphics.Color;

/** Tactical combat roles for Erekir units. */
public enum UnitRole {
    FRONT_TANK("Танки (фронт)", Color.valueOf("ffb347")),
    MECH_SUPPORT("Мехи (поддержка)", Color.valueOf("66d9ef")),
    AIR_FLANKER("Корабли (фланг/разведка)", Color.valueOf("7bed9f")),
    AIR_SIEGE("Осадные ракетоносцы", Color.valueOf("c586c0")),
    NON_COMBAT("Небоевой", Color.lightGray);

    public final String label;
    public final Color color;

    UnitRole(String label, Color color) {
        this.label = label;
        this.color = color;
    }

    public boolean isCombat() {
        return this != NON_COMBAT;
    }
}
