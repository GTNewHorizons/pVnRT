package com.gtnewhorizons.pvnrt.api;

import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

public interface GasAwareBlock {

    /// Gets the volume of a block, in litres. A standard block holds 1000L.
    /// @param meta The metadata for the given block, provided as an optimization. Guaranteed to equal [World#getBlockMetadata(int, int, int)].
    int pvnrt$getBlockVolume(World world, int x, int y, int z, int meta);

    /// Gets the mask of sides that allow gas flow. Each bit in the returned int maps to the [flag](ForgeDirection#flag)
    /// from [ForgeDirection].
    /// @param meta The metadata for the given block, provided as an optimization. Guaranteed to equal [World#getBlockMetadata(int, int, int)].
    int pvnrt$getGasFlowMask(World world, int x, int y, int z, int meta);

}
