package erekirassistant;

import erekirassistant.alerts.AlertMonitor;
import erekirassistant.army.FormationType;
import erekirassistant.army.FormationUnitAI;
import erekirassistant.army.TargetScorer;
import erekirassistant.defense.DefensePlanFactory;
import erekirassistant.graph.PowerHeatValidator;
import erekirassistant.graph.ValidationStatus;
import erekirassistant.logistics.CatapultNetworkPlanner;
import erekirassistant.logistics.DuctThroughputPlanner;
import erekirassistant.logistics.GridPathfinder;
import erekirassistant.logistics.HeatRouter;
import erekirassistant.logistics.LiquidRouter;
import erekirassistant.units.UnitProductionPlanFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EndToEnd400Test {

    @Test
    void fullErekirVeteranPipelineDecisionsAreCoherent() {
        // 1. Mining & Logistics: respect 15/s cap, bridge chaining guard, and cargo drone scaling
        assertEquals(15.0f, DuctThroughputPlanner.MAX_DUCT_ITEMS_PER_SEC, 1e-4f);
        assertTrue(GridPathfinder.wouldChainBridgesAirborne(5, 5, 8, 5, 0, 4));
        assertEquals(
            CatapultNetworkPlanner.RemoteTransportKind.CARGO_DRONE,
            CatapultNetworkPlanner.recommendRemoteTransport(18.0, true, true).kind()
        );

        // 2. Power, Heat & Neoplasia safety
        assertFalse(HeatRouter.isValidHeatSource("slag-incinerator"));
        assertFalse(LiquidRouter.canSwapTurbineForVentCondenser(100f, 20f, 180f));
        assertEquals(ValidationStatus.INVALID, PowerHeatValidator.validateNeoplasiaDrain(true, false));

        // 3. Defense layering & thin rock AoE
        assertEquals(DefensePlanFactory.TurretRole.FRONTLINE, DefensePlanFactory.classifyTurretRole("lustre"));
        assertEquals(DefensePlanFactory.TurretRole.LONG_RANGE, DefensePlanFactory.classifyTurretRole("titan"));
        assertTrue(DefensePlanFactory.isThinRockRidge(2, 2.5f));

        // 4. Units & Army surgical raiding + speed sync
        assertEquals(
            UnitProductionPlanFactory.TerrainMobility.HOVER_OR_AIR,
            UnitProductionPlanFactory.recommendUnitLineForTerrain(true, false, false)
        );
        assertTrue(UnitProductionPlanFactory.shouldPreferT3T4OverT5(120.0, true));
        assertTrue(TargetScorer.scoreEnemyBuildingMetrics(
            "beam-node", false, false, true, false, false, false, 1f, 40f, FormationType.FLANK_ENVELOPMENT
        ) > 150.0);
        assertEquals(2.3f, FormationUnitAI.clampGroupSyncSpeed(4.5f, 2.0f, false), 1e-4f);

        // 5. Strategic Alerts
        assertEquals(4, AlertMonitor.evaluateStrategicAlerts(true, true, true, true).size());
    }
}
