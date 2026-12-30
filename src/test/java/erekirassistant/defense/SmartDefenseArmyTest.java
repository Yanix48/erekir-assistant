package erekirassistant.defense;

import erekirassistant.army.ThreatMap;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SmartDefenseArmyTest {

    @Test
    void routeDangerScoreDetectsEnemyTurretZones() {
        List<ThreatMap.TurretThreat> enemies = List.of(
            new ThreatMap.TurretThreat(200f, 200f, 120f, "breach")
        );
        int dangerous = ThreatMap.routeDangerScore(enemies, 50f, 200f, 350f, 200f, 16f);
        int safe = ThreatMap.routeDangerScore(enemies, 50f, 500f, 350f, 500f, 16f);
        assertTrue(dangerous > 0);
        assertEquals(0, safe);
    }

    @Test
    void safeStandoffPointStaysOutsideEnemyTurretRange() {
        List<ThreatMap.TurretThreat> enemies = List.of(
            new ThreatMap.TurretThreat(500f, 500f, 180f, "titan")
        );
        float[] pt = ThreatMap.safeStandoffPoint(enemies, 100f, 100f, 500f, 500f, 140f);
        assertFalse(ThreatMap.isInsideTurretRange(enemies, pt[0], pt[1], 12f),
            "Standoff point should lie outside enemy turret range");
    }

    @Test
    void turretPlacementPrefersUncoveredGapsOverOverstacking() {
        List<ThreatMap.TurretThreat> stacked = List.of(
            new ThreatMap.TurretThreat(100f, 100f, 150f, "breach"),
            new ThreatMap.TurretThreat(110f, 100f, 150f, "breach"),
            new ThreatMap.TurretThreat(120f, 100f, 150f, "breach")
        );
        double uncoveredScore = DefenseCoverageAdvisor.scoreTurretPlacement(List.of(), 100f, 100f, 150f, 140f, 100f);
        double overstackedScore = DefenseCoverageAdvisor.scoreTurretPlacement(stacked, 100f, 100f, 150f, 140f, 100f);
        assertTrue(uncoveredScore > overstackedScore);
    }

    @Test
    void findsMostVulnerableUnprotectedDrillAndRetreatThreshold() {
        List<ThreatMap.TurretThreat> allied = List.of(
            new ThreatMap.TurretThreat(100f, 100f, 120f, "breach")
        );
        List<ThreatMap.TurretThreat> enemies = List.of(
            new ThreatMap.TurretThreat(520f, 500f, 150f, "sublimate")
        );
        List<DefenseCoverageAdvisor.AssetPoint> assets = List.of(
            new DefenseCoverageAdvisor.AssetPoint("Защищённый бур", 110f, 110f, 10.0f),
            new DefenseCoverageAdvisor.AssetPoint("Удалённый бур вольфрама", 400f, 480f, 10.0f)
        );

        DefenseCoverageAdvisor.AssetPoint vuln = DefenseCoverageAdvisor.findMostVulnerableAsset(assets, allied, enemies);
        assertNotNull(vuln);
        assertEquals("Удалённый бур вольфрама", vuln.label());

        assertTrue(DefenseCoverageAdvisor.shouldRetreatForRepair(0.30f, false));
        assertTrue(DefenseCoverageAdvisor.shouldRetreatForRepair(0.48f, true));
        assertFalse(DefenseCoverageAdvisor.shouldRetreatForRepair(0.75f, true));
    }
}
