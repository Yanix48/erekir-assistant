package erekirassistant.army;

/** Filters which combat unit roles are included in an army command order. */
public enum UnitFilter {
    ALL("Вся армия") {
        @Override
        public boolean matches(UnitRole role) {
            return role != null && role.isCombat();
        }
    },
    GROUND_ONLY("Только наземные (танки + мехи)") {
        @Override
        public boolean matches(UnitRole role) {
            return role == UnitRole.FRONT_TANK || role == UnitRole.MECH_SUPPORT;
        }
    },
    AIR_ONLY("Только авиация (корабли)") {
        @Override
        public boolean matches(UnitRole role) {
            return role == UnitRole.AIR_FLANKER || role == UnitRole.AIR_SIEGE;
        }
    },
    MECHS_AND_SIEGE("Мехи и осадные") {
        @Override
        public boolean matches(UnitRole role) {
            return role == UnitRole.MECH_SUPPORT || role == UnitRole.AIR_SIEGE;
        }
    };

    public final String label;

    UnitFilter(String label) {
        this.label = label;
    }

    public abstract boolean matches(UnitRole role);
}
