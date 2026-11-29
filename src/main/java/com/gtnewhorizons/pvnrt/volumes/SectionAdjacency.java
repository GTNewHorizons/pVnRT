package com.gtnewhorizons.pvnrt.volumes;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

/// Finds where volumes in two neighbouring sections touch.
public final class SectionAdjacency {

    private SectionAdjacency() { }

    /// Adds a border to `network` for each pair of volumes that share at least one open face. `firstPosition` is
    /// `first`'s position, and `towardsSecond` points from `first` to `second`. Requirement: the sections are adjacent in
    /// that direction, and not already linked.
    public static void link(@NotNull GasNetwork network, @NotNull GasSection first, @NotNull SectionPos firstPosition,
                            @NotNull GasSection second, @NotNull ForgeDirection towardsSecond) {
        ForgeDirection towardsFirst = towardsSecond.getOpposite();

        for (GasVolume firstVolume : first.volumes) {
            if (!firstVolume.hasOpenSide(towardsSecond)) continue;

            for (GasVolume secondVolume : second.volumes) {
                int sharedFaces = firstVolume.getSharedVoxelCount(secondVolume, towardsSecond, towardsFirst);

                if (sharedFaces > 0) {
                    network.addBorder(firstVolume, secondVolume, new OpeningPhysics(sharedFaces), firstPosition,
                        towardsSecond);
                }
            }
        }
    }

    /// Adds a border between `sky` and each of `section`'s volumes with an open face towards it. The volume is always
    /// the border's first side. Every open face on that side counts, since the sky is open everywhere. Requirement:
    /// `sky` is adjacent to `section`, which is at `position`, in direction `towardsSky`.
    public static void linkSky(@NotNull GasNetwork network, @NotNull GasSection section, @NotNull SectionPos position,
                               @NotNull SkyVolume sky, @NotNull ForgeDirection towardsSky) {
        for (GasVolume volume : section.volumes) {
            int openFaces = volume.getOpenFaceCount(towardsSky);

            if (openFaces > 0) {
                network.addBorder(volume, sky, new OpeningPhysics(openFaces), position, towardsSky);
            }
        }
    }
}
