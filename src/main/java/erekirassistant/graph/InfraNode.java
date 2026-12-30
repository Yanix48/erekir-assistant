package erekirassistant.graph;

import erekirassistant.mining.DrillGeometry;

import java.util.ArrayList;
import java.util.List;

/**
 * Node in the unified infrastructure graph representing a real or planned Erekir building.
 * Game-independent so graph construction and port/route validation can be unit tested without Mindustry runtime.
 */
public final class InfraNode {
    public static final int[] DX = {1, 0, -1, 0};
    public static final int[] DY = {0, 1, 0, -1};

    public enum Role {
        GENERIC,
        CORE,
        DRILL,
        FACTORY,
        TURRET,
        ITEM_DUCT,
        ITEM_ROUTER,
        ITEM_BRIDGE,
        ITEM_UNLOADER,
        LIQUID_CONDUIT,
        LIQUID_ROUTER,
        LIQUID_BRIDGE,
        LIQUID_PUMP,
        POWER_NODE,
        POWER_GENERATOR,
        HEAT_PRODUCER,
        HEAT_ROUTER
    }

    public final String id;
    public final String blockName;
    public final int x;
    public final int y;
    public final int size;
    public final int sizeOffset;
    public final int rotation;
    public final NodeState state;
    public final int stepIndex;
    public final Role role;

    public final boolean acceptsItems;
    public final boolean outputsItems;
    public final boolean acceptsLiquids;
    public final boolean outputsLiquids;
    public final boolean requiresPower;
    public final boolean producesPower;
    public final int powerRange;
    public final boolean acceptsHeat;
    public final boolean outputsHeat;

    public InfraNode(
        String id,
        String blockName,
        int x,
        int y,
        int size,
        int rotation,
        NodeState state,
        int stepIndex,
        Role role,
        boolean acceptsItems,
        boolean outputsItems,
        boolean acceptsLiquids,
        boolean outputsLiquids,
        boolean requiresPower,
        boolean producesPower,
        int powerRange,
        boolean acceptsHeat,
        boolean outputsHeat
    ) {
        this.id = id;
        this.blockName = blockName == null ? "" : blockName;
        this.x = x;
        this.y = y;
        this.size = Math.max(1, size);
        this.sizeOffset = DrillGeometry.offset(this.size);
        this.rotation = rotation & 3;
        this.state = state;
        this.stepIndex = stepIndex;
        this.role = role == null ? Role.GENERIC : role;
        this.acceptsItems = acceptsItems;
        this.outputsItems = outputsItems;
        this.acceptsLiquids = acceptsLiquids;
        this.outputsLiquids = outputsLiquids;
        this.requiresPower = requiresPower;
        this.producesPower = producesPower;
        this.powerRange = Math.max(0, powerRange);
        this.acceptsHeat = acceptsHeat;
        this.outputsHeat = outputsHeat;
    }

    public int minX() { return x + sizeOffset; }
    public int minY() { return y + sizeOffset; }
    public int maxX() { return minX() + size - 1; }
    public int maxY() { return minY() + size - 1; }

    public boolean containsTile(int tx, int ty) {
        return tx >= minX() && tx <= maxX() && ty >= minY() && ty <= maxY();
    }

    /** For 1x1 directional transport blocks, returns the tile directly in front of {@code rotation}. */
    public int frontX() { return x + DX[rotation]; }
    public int frontY() { return y + DY[rotation]; }

    /** All tiles immediately adjacent to the building's footprint perimeter. */
    public List<int[]> perimeterTiles() {
        List<int[]> out = new ArrayList<>();
        int x0 = minX(), y0 = minY(), x1 = maxX(), y1 = maxY();
        for (int tx = x0; tx <= x1; tx++) {
            out.add(new int[]{tx, y1 + 1, 1});
            out.add(new int[]{tx, y0 - 1, 3});
        }
        for (int ty = y0; ty <= y1; ty++) {
            out.add(new int[]{x1 + 1, ty, 0});
            out.add(new int[]{x0 - 1, ty, 2});
        }
        return out;
    }

    public boolean isItemTransport() {
        return role == Role.ITEM_DUCT || role == Role.ITEM_ROUTER
            || role == Role.ITEM_BRIDGE || role == Role.ITEM_UNLOADER;
    }

    public boolean isLiquidTransport() {
        return role == Role.LIQUID_CONDUIT || role == Role.LIQUID_ROUTER
            || role == Role.LIQUID_BRIDGE;
    }

    public boolean isPowerInfra() {
        return role == Role.POWER_NODE || role == Role.POWER_GENERATOR || requiresPower || producesPower;
    }

    public boolean isHeatInfra() {
        return role == Role.HEAT_PRODUCER || role == Role.HEAT_ROUTER || acceptsHeat || outputsHeat;
    }

    public static long pack(int tx, int ty) {
        return (((long) tx) << 32) | (ty & 0xffffffffL);
    }
}
