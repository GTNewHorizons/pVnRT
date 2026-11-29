package com.gtnewhorizons.pvnrt.volumes;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/// One world's loaded volumes and the borders between them. Kept up to date as chunks load and unload (see
/// [ChunkLinker]), so ticking never has to rediscover them.
///
/// Also tracks which volumes are awake. Only awake volumes are ticked; a volume falls asleep once all its borders are
/// balanced, and wakes when a neighbour sends it gas, when it's linked, or when [GasVolume#wake] is called.
///
/// Not thread safe. Only changed on the server thread while the world's gas tick isn't running.
public class GasNetwork {

    private final ReferenceOpenHashSet<GasVolume> volumes = new ReferenceOpenHashSet<>();
    private final ReferenceOpenHashSet<VolumeBorder> borders = new ReferenceOpenHashSet<>();
    private ReferenceOpenHashSet<GasVolume> awake = new ReferenceOpenHashSet<>();

    /// Every loaded volume, not including sky. Must not be modified by callers.
    public @NotNull ReferenceOpenHashSet<GasVolume> getVolumes() {
        return volumes;
    }

    /// Every border between loaded volumes, including borders with the sky. Must not be modified by callers.
    public @NotNull ReferenceOpenHashSet<VolumeBorder> getBorders() {
        return borders;
    }

    /// The volumes to tick next tick. Must not be modified by callers.
    public @NotNull ReferenceOpenHashSet<GasVolume> getAwakeVolumes() {
        return awake;
    }

    /// Adds the section's volumes awake, without linking them to anything.
    public void addSection(@NotNull GasSection section) {
        for (GasVolume volume : section.volumes) {
            volume.network = this;
            volumes.add(volume);
            awake.add(volume);
        }
    }

    /// Removes the section's volumes and every border they have.
    public void removeSection(@NotNull GasSection section) {
        for (GasVolume volume : section.volumes) {
            removeBorders(volume);
            volumes.remove(volume);
            awake.remove(volume);
            volume.network = null;
        }
    }

    /// Creates a border and records it on both volumes, waking them so they settle against each other. `position` is
    /// the first volume's section, and `side` points from it towards the second volume.
    public @NotNull VolumeBorder addBorder(@NotNull GasVolume first, @NotNull GasVolume second, int sharedFaces,
                                           @NotNull SectionPos position, @NotNull ForgeDirection side) {
        VolumeBorder border = new VolumeBorder(first, second, sharedFaces, position, side);

        borders.add(border);
        first.borders.add(border);
        second.borders.add(border);

        wake(first);
        wake(second);

        return border;
    }

    public void removeBorder(@NotNull VolumeBorder border) {
        borders.remove(border);
        border.getFirst().borders.remove(border);
        border.getSecond().borders.remove(border);
    }

    /// Makes sure `volume` is ticked next tick. Does nothing for volumes outside this network, like the sky.
    public void wake(@NotNull GasVolume volume) {
        if (volume.network == this) {
            awake.add(volume);
        }
    }

    /// Swaps in the volumes to tick next tick, and returns the previous set for reuse. Called by [NetworkTick] at the
    /// end of each tick.
    @NotNull
    ReferenceOpenHashSet<GasVolume> replaceAwake(@NotNull ReferenceOpenHashSet<GasVolume> next) {
        ReferenceOpenHashSet<GasVolume> previous = awake;

        awake = next;

        return previous;
    }

    private void removeBorders(GasVolume volume) {
        for (int i = volume.borders.size() - 1; i >= 0; i--) {
            removeBorder(volume.borders.get(i));
        }
    }
}
