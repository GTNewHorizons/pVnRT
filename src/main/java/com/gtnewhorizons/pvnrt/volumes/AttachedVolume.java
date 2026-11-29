package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

/// A gas volume owned by something other than a section, like a machine's tank or the inside of a network of pipes.
/// It has no section faces, so it only exchanges gas and heat through links its owner makes with
/// [GasNetwork#addBorder].
///
/// Its owners are counted per chunk, so the chunks holding them are marked modified when its gas changes and their tile
/// entities save it. A pipe network spanning several chunks has owners in each.
///
/// A pipe network's gas can follow its pipes as the network splits and merges: a pipe leaving takes its share with
/// [#splitOff], and a pipe joining brings its share back with [#absorb]. Each share has the same pressure and
/// temperature as the gas it came from, so gas is conserved however the network is rearranged.
///
/// Not thread safe: only used on the server thread outside the gas tick.
public class AttachedVolume extends GasVolume {

    /// Attached volumes aren't on any section face. Shared between every attached volume and never written.
    private static final long[][] NO_SIDES = new long[6][4];

    /// Owners per [ChunkCoordIntPair#chunkXZ2Int] key.
    private final Long2IntOpenHashMap ownerCounts = new Long2IntOpenHashMap();

    public AttachedVolume(@Nonnegative long litres) {
        super(new GasMixture(litres), NO_SIDES);
    }

    /// Records an owner in the chunk at `chunkX`, `chunkZ`. Call once per owning block, like once per pipe.
    public void addOwner(int chunkX, int chunkZ) {
        ownerCounts.addTo(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ), 1);
    }

    /// Requirement: an owner was added in this chunk and not removed since.
    public void removeOwner(int chunkX, int chunkZ) {
        long key = ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ);

        if (ownerCounts.addTo(key, -1) <= 1) {
            ownerCounts.remove(key);
        }
    }

    @Override
    void markOwnersModified(@NotNull ChunkProviderServer provider) {
        for (long key : ownerCounts.keySet()) {
            markModified(provider, key);
        }
    }

    /// Grows by `litres` and takes in all of `stash`'s gas, as when a pipe joins a network carrying its share. `stash`
    /// is left empty. Wakes the volume.
    public void absorb(@Nullable GasMixture stash, @Nonnegative long litres) {
        mixture.setVolume(mixture.getVolume() + litres);

        if (stash != null) {
            absorb(stash);
        } else {
            wake();
        }
    }

    /// Shrinks by `litres` and returns that share of the gas, as when a pipe leaves a network: the same fraction of
    /// every gas and of the energy, in a new mixture `litres` in size, so it has the same pressure and temperature.
    /// Wakes the volume. Requirement: `litres` is at most the volume's size. A volume that has shrunk to nothing should
    /// be removed from its network by its owner.
    @Contract("_ -> new")
    public @NotNull GasMixture splitOff(@Nonnegative long litres) {
        long total = mixture.getVolume();
        GasMixture share = extractFraction(total > 0 ? (double) litres / total : 0, litres);

        mixture.setVolume(total - litres);

        return share;
    }

    /// A copy of the share of the gas that `litres` of this volume hold, without removing it, so an owner can save its
    /// share while staying in the network.
    @Contract("_ -> new")
    public @NotNull GasMixture copyShare(@Nonnegative long litres) {
        long total = mixture.getVolume();
        GasMixture share = new GasMixture(litres);

        if (total > 0) {
            mixture.copy().transferFraction(share, (double) litres / total);
        }

        return share;
    }
}
