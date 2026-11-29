package com.gtnewhorizons.pvnrt.flow;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.volumes.SectionPos;

/// One border's bulk flow as players see it.
///
/// @param position The section the border is on a face of.
/// @param side The face of that section, as a [ForgeDirection] ordinal. Positive velocities flow out through it.
/// @param faces The voxels on that face gas flows through, as four 64-bit words indexed like
///              [com.gtnewhorizons.pvnrt.volumes.GasVolume#sideMasks]. Must not be modified.
/// @param velocity Gas speed through the face in m/s, signed: positive flows out of `position` through `side`.
/// @param color The flowing gas's colour as ARGB, alpha being how visible it is.
public record VisibleFlow(@NotNull SectionPos position, int side, long @NotNull [] faces, float velocity, int color) {

    public @NotNull ForgeDirection getSide() {
        return ForgeDirection.getOrientation(side);
    }

    /// The number of voxels gas flows through.
    public int getFaceCount() {
        int count = 0;

        for (long word : faces) {
            count += Long.bitCount(word);
        }

        return count;
    }
}
