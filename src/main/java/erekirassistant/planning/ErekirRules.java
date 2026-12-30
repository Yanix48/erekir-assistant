package erekirassistant.planning;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Liquid;
import mindustry.type.LiquidStack;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.consumers.Consume;
import mindustry.world.consumers.ConsumeItemDynamic;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.consumers.ConsumeLiquid;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.consumers.ConsumeLiquids;
import mindustry.world.consumers.ConsumePower;

import java.util.ArrayList;
import java.util.List;

/**
 * Authoritative Mindustry v8 (Erekir-only) rules helper.
 * Reads block consumers dynamically (filtering out optional/booster consumers)
 * and validates placement/replacement against {@link Build#validPlace}.
 */
public final class ErekirRules {
    private ErekirRules() {}

    /** Returns only mandatory (non-optional, non-booster) liquid inputs for a block. */
    public static List<LiquidStack> mandatoryLiquids(Block block) {
        List<LiquidStack> out = new ArrayList<>();
        if (block == null || block.consumers == null) return out;
        for (Consume c : block.consumers) {
            if (c == null || c.optional || c.booster) continue;
            if (c instanceof ConsumeLiquid cl && cl.liquid != null) {
                out.add(new LiquidStack(cl.liquid, cl.amount));
            } else if (c instanceof ConsumeLiquids cls && cls.liquids != null) {
                for (LiquidStack ls : cls.liquids) {
                    if (ls != null && ls.liquid != null) out.add(ls);
                }
            }
        }
        return out;
    }

    /** Returns only mandatory (non-optional, non-booster) item inputs for a block. */
    public static List<ItemStack> mandatoryItems(Block block) {
        List<ItemStack> out = new ArrayList<>();
        if (block == null || block.consumers == null) return out;
        for (Consume c : block.consumers) {
            if (c == null || c.optional || c.booster) continue;
            if (c instanceof ConsumeItems ci && ci.items != null) {
                for (ItemStack is : ci.items) {
                    if (is != null && is.item != null) out.add(is);
                }
            } else if (c instanceof ConsumeItemDynamic) {
                // Dynamic item consumers (e.g. unit factories) are handled by their specific recipe
            }
        }
        return out;
    }

    /** Checks whether {@code block} can be legally placed or replaced at {@code (x, y, rot)} for {@code team}. */
    public static boolean validPlaceOrReplace(Block block, Team team, int x, int y, int rot) {
        if (block == null || team == null || Vars.world == null) return false;
        Tile tile = Vars.world.tile(x, y);
        if (tile == null) return false;
        if (Build.validPlace(block, team, x, y, rot)) return true;
        if (tile.build != null && tile.team() == team && tile.block() != null) {
            return block.canReplace(tile.block()) && Build.validPlaceIgnoreUnits(block, team, x, y, rot, true, true);
        }
        return false;
    }

    /** Returns true if the item belongs to Erekir's progression. */
    public static boolean isErekirItem(Item item) {
        if (item == null) return false;
        return item == Items.beryllium
            || item == Items.graphite
            || item == Items.silicon
            || item == Items.tungsten
            || item == Items.oxide
            || item == Items.thorium
            || item == Items.carbide
            || item == Items.surgeAlloy
            || item == Items.phaseFabric
            || item == Items.sand
            || item == Items.dormantCyst
            || item == Items.fissileMatter;
    }

    /** Returns true if the liquid belongs to Erekir's progression. */
    public static boolean isErekirLiquid(Liquid liquid) {
        if (liquid == null) return false;
        return liquid == Liquids.water
            || liquid == Liquids.slag
            || liquid == Liquids.arkycite
            || liquid == Liquids.ozone
            || liquid == Liquids.hydrogen
            || liquid == Liquids.nitrogen
            || liquid == Liquids.cyanogen
            || liquid == Liquids.neoplasm
            || liquid == Liquids.gallium;
    }

    /** Returns the standard Erekir item transport block (Duct or SurgeConveyor when unlocked & affordable). */
    public static Block preferredDuct(boolean highThroughput, Team team) {
        if (highThroughput && Blocks.surgeConveyor.unlockedNow() && team != null && team.core() != null
            && team.core().items.get(Items.surgeAlloy) >= 30) {
            return Blocks.surgeConveyor;
        }
        return Blocks.duct;
    }

    /** Dynamic recipe description extracted directly from Mindustry's Block/Crafter API. */
    public record RecipeSpec(
        String blockName,
        float craftTimeSec,
        float powerPerSec,
        float heatRequired,
        List<ItemStack> itemInputs,
        List<LiquidStack> liquidInputs,
        List<ItemStack> itemOutputs,
        List<LiquidStack> liquidOutputs,
        boolean hasOptionalBooster,
        List<ItemStack> optionalItemInputs,
        List<LiquidStack> optionalLiquidInputs,
        boolean dynamicRecipe
    ) {
        public RecipeSpec(
            String blockName, float craftTimeSec, float powerPerSec, float heatRequired,
            List<ItemStack> itemInputs, List<LiquidStack> liquidInputs,
            List<ItemStack> itemOutputs, List<LiquidStack> liquidOutputs, boolean hasOptionalBooster
        ) {
            this(blockName, craftTimeSec, powerPerSec, heatRequired,
                itemInputs, liquidInputs, itemOutputs, liquidOutputs,
                hasOptionalBooster, List.of(), List.of(), false);
        }
    }

    /** Dynamically inspects a Mindustry block's recipe, power, heat, and mandatory/optional consumers. */
    public static RecipeSpec inspectRecipe(Block block) {
        if (block == null) return null;
        float craftSec = 1f;
        List<ItemStack> itemOut = new ArrayList<>();
        List<LiquidStack> liqOut = new ArrayList<>();
        if (block instanceof GenericCrafter gc) {
            craftSec = Math.max(0.05f, gc.craftTime / 60f);
            if (gc.outputItems != null) {
                for (ItemStack is : gc.outputItems) if (is != null) itemOut.add(is);
            } else if (gc.outputItem != null) {
                itemOut.add(gc.outputItem);
            }
            if (gc.outputLiquids != null) {
                for (LiquidStack ls : gc.outputLiquids) if (ls != null) liqOut.add(ls);
            } else if (gc.outputLiquid != null) {
                liqOut.add(gc.outputLiquid);
            }
        }
        float heatReq = (block instanceof HeatCrafter hc) ? hc.heatRequirement : 0f;
        float powerPerSec = 0f;
        boolean hasBooster = false;
        boolean isDynamic = false;
        List<ItemStack> optItems = new ArrayList<>();
        List<LiquidStack> optLiquids = new ArrayList<>();
        if (block.consumers != null) {
            for (Consume c : block.consumers) {
                if (c == null) continue;
                if (c instanceof ConsumeItemDynamic) {
                    isDynamic = true;
                }
                if (c.optional || c.booster) {
                    hasBooster = true;
                    if (c instanceof ConsumeItems ci && ci.items != null) {
                        for (ItemStack is : ci.items) if (is != null && is.item != null) optItems.add(is);
                    } else if (c instanceof ConsumeLiquid cl && cl.liquid != null) {
                        optLiquids.add(new LiquidStack(cl.liquid, cl.amount));
                    } else if (c instanceof ConsumeLiquids cls && cls.liquids != null) {
                        for (LiquidStack ls : cls.liquids) if (ls != null && ls.liquid != null) optLiquids.add(ls);
                    }
                    continue;
                }
                if (c instanceof ConsumePower cp) {
                    powerPerSec += cp.usage * 60f;
                }
            }
        }
        return new RecipeSpec(
            block.name, craftSec, powerPerSec, heatReq,
            mandatoryItems(block), mandatoryLiquids(block),
            List.copyOf(itemOut), List.copyOf(liqOut), hasBooster,
            List.copyOf(optItems), List.copyOf(optLiquids), isDynamic
        );
    }
}
