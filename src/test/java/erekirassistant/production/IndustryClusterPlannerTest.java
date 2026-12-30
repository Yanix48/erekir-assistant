package erekirassistant.production;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IndustryClusterPlannerTest {
    @Test
    void recognizesAllCraftedErekirItems() {
        assertTrue(IndustryClusterPlanner.isCraftedItem("silicon"));
        assertTrue(IndustryClusterPlanner.isCraftedItem("oxide"));
        assertTrue(IndustryClusterPlanner.isCraftedItem("carbide"));
        assertTrue(IndustryClusterPlanner.isCraftedItem("surge-alloy"));
        assertTrue(IndustryClusterPlanner.isCraftedItem("phase-fabric"));
        assertFalse(IndustryClusterPlanner.isCraftedItem("beryllium"));
        assertFalse(IndustryClusterPlanner.isCraftedItem("sand"));
        assertFalse(IndustryClusterPlanner.isCraftedItem((String) null));
        assertFalse(IndustryClusterPlanner.isCraftedItem((mindustry.type.Item) null));
    }

    @Test
    void orientationsHaveOrthogonalAxesAndValidDirs() {
        for (IndustryClusterPlanner.Orientation o : IndustryClusterPlanner.Orientation.values()) {
            assertEquals(0, o.axisDx * o.outDx + o.axisDy * o.outDy);
            assertEquals(-o.outDx, o.inDx);
            assertEquals(-o.outDy, o.inDy);
            assertEquals((o.outDir + 2) & 3, o.inDir);
            assertTrue(o.axisDir >= 0 && o.axisDir <= 3);
            assertTrue(o.revAxisDir >= 0 && o.revAxisDir <= 3);
        }
    }
}
