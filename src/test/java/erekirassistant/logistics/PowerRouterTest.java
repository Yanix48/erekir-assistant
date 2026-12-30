package erekirassistant.logistics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PowerRouterTest {

    @Test
    void detectsClearAndBlockedOrthogonalBeams() {
        boolean[][] blocked = new boolean[10][10];
        blocked[4][2] = true; // obstacle between (1, 2) and (7, 2)

        assertFalse(PowerRouter.isLineClear(1, 2, 7, 2, blocked));
        assertTrue(PowerRouter.isLineClear(1, 5, 7, 5, blocked));
        assertFalse(PowerRouter.isLineClear(1, 2, 5, 5, blocked)); // diagonal is invalid
    }
}
