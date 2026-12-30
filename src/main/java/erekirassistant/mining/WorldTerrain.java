package erekirassistant.mining;

import erekirassistant.safety.SafeBuild;
import erekirassistant.sector.FogHelper;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.meta.Attribute;

import java.util.HashSet;
import java.util.Set;

/**
 * Live Mindustry world adapter for {@link DepositScanner} and {@link DrillPacker}.
 * Maps {@link Item} to positive integer ore IDs ({@code item.id + 1}, with {@code 0} = no ore).
 */
public final class WorldTerrain implements Terrain {
    private final Team team;
    private final Set<Long> protectedTiles;
    private final Set<Long> reserved;
    private final Set<Long> minedWallTiles = new HashSet<>();
    private final Set<Long> minedWallFaces = new HashSet<>();
    private final Set<Long> minedFloorTiles = new HashSet<>();
    private final int w;
    private final int h;

    public WorldTerrain(Team team, Set<Long> reserved) {
        this.team = team;
        this.reserved = reserved != null ? reserved : Set.of();
        this.protectedTiles = SafeBuild.protectedTiles(team);
        this.w = Vars.world != null ? Vars.world.width() : 0;
        this.h = Vars.world != null ? Vars.world.height() : 0;
        OreScanner.collectMinedTiles(team, minedWallTiles, minedFloorTiles);
        OreScanner.collectMinedFaces(team, minedWallFaces, minedFloorTiles);
    }

    public static int idFromItem(Item item) {
        return item != null ? item.id + 1 : 0;
    }

    public static Item itemFromId(int oreId) {
        if (oreId <= 0 || Vars.content == null) return null;
        return Vars.content.item(oreId - 1);
    }

    @Override
    public int width() {
        return w;
    }

    @Override
    public int height() {
        return h;
    }

    @Override
    public boolean discovered(int x, int y) {
        return inBounds(x, y) && FogHelper.isDiscovered(team, x, y);
    }

    @Override
    public boolean free(int x, int y) {
        if (!inBounds(x, y)) return false;
        if (!SafeBuild.tileFree(x, y)) return false;
        long k = Terrain.pack(x, y);
        return !protectedTiles.contains(k) && !reserved.contains(k);
    }

    @Override
    public int floorOre(int x, int y) {
        if (Vars.world == null || !inBounds(x, y)) return 0;
        Tile t = Vars.world.tile(x, y);
        if (t == null || (t.block() != Blocks.air && !t.block().alwaysReplace)) return 0;
        return idFromItem(t.drop());
    }

    @Override
    public int wallOre(int x, int y) {
        if (Vars.world == null || !inBounds(x, y)) return 0;
        Tile t = Vars.world.tile(x, y);
        if (t == null) return 0;
        return idFromItem(t.wallDrop());
    }

    @Override
    public int crushOre(int x, int y) {
        if (Vars.world == null || !inBounds(x, y)) return 0;
        Tile t = Vars.world.tile(x, y);
        if (t == null || t.block() == Blocks.air || !t.solid()) return 0;
        if (t.block().attributes.get(Attribute.sand) > 0f) {
            return idFromItem(Items.sand);
        }
        return 0;
    }

    @Override
    public float crushEfficiency(int x, int y) {
        if (Vars.world == null || !inBounds(x, y)) return 0f;
        Tile t = Vars.world.tile(x, y);
        if (t == null || t.block() == Blocks.air || !t.solid()) return 0f;
        return Math.max(0f, t.block().attributes.get(Attribute.sand));
    }

    @Override
    public boolean solid(int x, int y) {
        if (Vars.world == null || !inBounds(x, y)) return true;
        Tile t = Vars.world.tile(x, y);
        return t == null || t.solid();
    }

    @Override
    public boolean claimed(int x, int y) {
        long k = Terrain.pack(x, y);
        return minedWallTiles.contains(k) || minedFloorTiles.contains(k);
    }

    @Override
    public boolean claimed(int x, int y, int rot) {
        return minedWallFaces.contains(Terrain.packFace(x, y, rot));
    }
}
