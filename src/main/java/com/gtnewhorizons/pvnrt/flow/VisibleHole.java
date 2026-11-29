package com.gtnewhorizons.pvnrt.flow;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

/// Gas rushing through a newly opened block between volumes whose pressures haven't evened out yet, as players see it.
/// See [com.gtnewhorizons.pvnrt.volumes.PressureHolds].
///
/// @param side The direction gas goes through the hole when `velocity` is positive, as a [ForgeDirection] ordinal.
/// @param velocity Gas speed through the hole in m/s, signed like `side`.
/// @param color The flowing gas's colour as ARGB, alpha being how visible it is.
public record VisibleHole(int x, int y, int z, int side, float velocity, int color) {

    public @NotNull ForgeDirection getSide() {
        return ForgeDirection.getOrientation(side);
    }
}
