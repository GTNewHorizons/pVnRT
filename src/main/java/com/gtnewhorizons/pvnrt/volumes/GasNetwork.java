package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/// One world's loaded volumes and the borders between them. Kept up to date as chunks load and unload (see
/// [ChunkLinker]), so ticking never has to rediscover them.
///
/// Also tracks which volumes are awake. Only awake volumes are ticked; a volume falls asleep once all its borders are
/// balanced, and wakes when a neighbour sends it gas, when it's linked, or when [GasVolume#wake] is called.
///
/// Not thread safe. Only changed on the server thread while the world's gas tick isn't running.
public class GasNetwork {

    /// Null outside development; see [GasLedger].
    final @Nullable GasLedger ledger = GasLedger.ENABLED ? new GasLedger() : null;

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

    /// Adds the section's volumes awake, without linking them to anything. The section is in the chunk at `chunkX`,
    /// `chunkZ`, which is marked modified whenever their gas changes.
    public void addSection(@NotNull GasSection section, int chunkX, int chunkZ) {
        long chunkKey = ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ);

        for (GasVolume volume : section.volumes) {
            volume.ownerChunk = chunkKey;
            addVolume(volume);
        }
    }

    /// Removes the section's volumes and every border they have.
    public void removeSection(@NotNull GasSection section) {
        for (GasVolume volume : section.volumes) {
            removeVolume(volume);
        }
    }

    /// Adds a volume awake, without linking it to anything. Requirement: it isn't in a network.
    public void addVolume(@NotNull GasVolume volume) {
        volume.network = this;
        volumes.add(volume);
        awake.add(volume);
        recordEnergy(volume.mixture.getEnergy());
    }

    /// Removes a volume and every border it has. Its neighbours are woken, since they lost a border.
    public void removeVolume(@NotNull GasVolume volume) {
        removeBorders(volume);
        volumes.remove(volume);
        awake.remove(volume);
        volume.network = null;
        recordEnergy(-volume.mixture.getEnergy());
    }

    /// The development energy ledger, or null outside development.
    public @Nullable GasLedger getLedger() {
        return ledger;
    }

    /// Records energy entering or leaving the network's volumes in the ledger, if there is one.
    void recordEnergy(long energy) {
        if (ledger != null) {
            ledger.record(energy);
        }
    }

    /// Creates a border and records it on both volumes, waking them so they settle against each other. For a border on
    /// a section face, `position` is the first volume's section and `side` points from it towards the second volume;
    /// both are null for other links.
    public @NotNull VolumeBorder addBorder(@NotNull GasVolume first, @NotNull GasVolume second,
                                           @NotNull BorderPhysics physics, @Nullable SectionPos position,
                                           @Nullable ForgeDirection side) {
        VolumeBorder border = new VolumeBorder(first, second, physics, position, side);

        borders.add(border);
        first.borders.add(border);
        second.borders.add(border);

        wake(first);
        wake(second);

        return border;
    }

    /// Removes a border, waking both volumes: they may now settle differently, and the border's last flows are gone.
    public void removeBorder(@NotNull VolumeBorder border) {
        borders.remove(border);
        border.getFirst().borders.remove(border);
        border.getSecond().borders.remove(border);

        wake(border.getFirst());
        wake(border.getSecond());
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
