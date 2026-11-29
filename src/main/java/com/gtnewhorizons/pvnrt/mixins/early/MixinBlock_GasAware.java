package com.gtnewhorizons.pvnrt.mixins.early;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import com.gtnewhorizons.pvnrt.api.GasAwareBlock;
import com.gtnewhorizons.pvnrt.mixins.AutoMixin;

/// Default gas behaviour for every block: full solid cubes and liquids keep gas out; everything else (air, and partial
/// blocks like torches, fences and slabs) holds a full block of gas and lets it through every side. Blocks that need
/// partial volumes or one-sided seals implement [GasAwareBlock] themselves.
@Mixin(Block.class)
@AutoMixin(description = "Add default GasAwareBlock impl to all blocks")
public abstract class MixinBlock_GasAware implements GasAwareBlock {

    @Unique
    private static final int pvnrt$FULL_VOLUME = 1000;

    @Unique
    private static final int pvnrt$ALL_SIDES = 0b111111;

    @Shadow
    public abstract Material getMaterial();

    @Shadow
    public abstract double getBlockBoundsMinX();

    @Shadow
    public abstract double getBlockBoundsMinY();

    @Shadow
    public abstract double getBlockBoundsMinZ();

    @Shadow
    public abstract double getBlockBoundsMaxX();

    @Shadow
    public abstract double getBlockBoundsMaxY();

    @Shadow
    public abstract double getBlockBoundsMaxZ();

    @Override
    public int pvnrt$getBlockVolume(World world, int x, int y, int z, int meta) {
        return pvnrt$isGasTight() ? 0 : pvnrt$FULL_VOLUME;
    }

    @Override
    public int pvnrt$getGasFlowMask(World world, int x, int y, int z, int meta) {
        return pvnrt$isGasTight() ? 0 : pvnrt$ALL_SIDES;
    }

    /// Full solid cubes and liquids keep gas out. Uses the block's default bounds rather than its per-position bounds,
    /// so it doesn't change any block state and is safe off the main thread. A few blocks resize their shared bounds
    /// while rendering, so their answer can briefly differ between calls.
    @Unique
    private boolean pvnrt$isGasTight() {
        Material material = getMaterial();

        if (material.isLiquid()) return true;

        return material.blocksMovement()
            && getBlockBoundsMinX() == 0 && getBlockBoundsMinY() == 0 && getBlockBoundsMinZ() == 0
            && getBlockBoundsMaxX() == 1 && getBlockBoundsMaxY() == 1 && getBlockBoundsMaxZ() == 1;
    }
}
