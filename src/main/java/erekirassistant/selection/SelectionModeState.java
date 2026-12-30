package erekirassistant.selection;

/** Small state holder that guarantees only one map-selection mode is active at a time. */
public final class SelectionModeState {
    private SelectionMode active = SelectionMode.NONE;

    public SelectionMode active() {
        return active;
    }

    public boolean isActive(SelectionMode mode) {
        return active == mode;
    }

    /** Activating a mode atomically replaces any previously active mode. */
    public void activate(SelectionMode mode) {
        active = mode == null ? SelectionMode.NONE : mode;
    }

    public void clear() {
        active = SelectionMode.NONE;
    }
}
