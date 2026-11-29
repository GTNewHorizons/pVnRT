package com.gtnewhorizons.pvnrt.volumes;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

/// Where a held section's temporary link passes: a newly opened block, and the direction from it into the border's
/// second volume, which is the way gas goes when it flows from the first volume to the second.
public record HoleSite(int x, int y, int z, @NotNull ForgeDirection side) {}
