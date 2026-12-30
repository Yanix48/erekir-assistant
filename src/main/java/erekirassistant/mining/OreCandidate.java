package erekirassistant.mining;

import mindustry.type.Item;

/** A promising ore tile (floor or wall), with a local estimate of deposit density. */
public record OreCandidate(Item item, int tileX, int tileY, int nearbyTiles, float distance, boolean wallOre) {
    public String coordinates() {
        return tileX + ", " + tileY;
    }
}
