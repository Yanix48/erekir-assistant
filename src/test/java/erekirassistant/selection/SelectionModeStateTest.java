package erekirassistant.selection;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SelectionModeStateTest {
    @Test
    void activatingNewModeReplacesPreviousMode() {
        SelectionModeState state = new SelectionModeState();
        state.activate(SelectionMode.CONNECT);
        assertTrue(state.isActive(SelectionMode.CONNECT));

        state.activate(SelectionMode.ARMY);
        assertFalse(state.isActive(SelectionMode.CONNECT));
        assertTrue(state.isActive(SelectionMode.ARMY));
        assertEquals(SelectionMode.ARMY, state.active());
    }

    @Test
    void clearAndNullActivationReturnToNone() {
        SelectionModeState state = new SelectionModeState();
        state.activate(SelectionMode.MINING);
        state.clear();
        assertEquals(SelectionMode.NONE, state.active());

        state.activate(SelectionMode.DEFENSE);
        state.activate(null);
        assertEquals(SelectionMode.NONE, state.active());
    }
}
