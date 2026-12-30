package erekirassistant.sector;

import mindustry.Vars;
import mindustry.game.Team;
import mindustry.world.Tile;

/** Enforces strict fog-of-war visibility so the assistant only sees what the player has discovered. */
public final class FogHelper {
    private FogHelper() {}

    public static boolean isFogEnabled() {
        return Vars.state != null && Vars.state.rules != null && Vars.state.rules.fog;
    }

    public static boolean isDiscovered(Team team, int tileX, int tileY) {
        if (team == null) return false;
        if (!isFogEnabled() || Vars.fogControl == null) return true;
        if (Vars.world == null || tileX < 0 || tileY < 0 || tileX >= Vars.world.width() || tileY >= Vars.world.height()) {
            return false;
        }
        if (!Vars.state.rules.staticFog) {
            return Vars.fogControl.isVisibleTile(team, tileX, tileY);
        }
        return Vars.fogControl.isDiscovered(team, tileX, tileY);
    }

    public static boolean isDiscoveredWorld(Team team, float worldX, float worldY) {
        if (team == null) return false;
        if (!isFogEnabled() || Vars.fogControl == null) return true;
        Tile tile = Vars.world != null ? Vars.world.tileWorld(worldX, worldY) : null;
        if (tile == null) return false;
        return isDiscovered(team, tile.x, tile.y);
    }

    /** Checks active live visibility (not just previously explored ghost tiles) for enemy units. */
    public static boolean isVisibleWorld(Team team, float worldX, float worldY) {
        if (team == null) return false;
        if (!isFogEnabled() || Vars.fogControl == null) return true;
        return Vars.fogControl.isVisible(team, worldX, worldY);
    }
}
