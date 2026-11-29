package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.util.ForgeDirection;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class GasVolume {

    /// Holds this volume's size in litres, so there is no separate volume field.
    public final GasMixture mixture;

    public final long[][] sideMasks;

    /// This tick's borders with volumes in neighbouring sections. Rebuilt every tick by [VolumeTicker]; never saved or
    /// copied.
    public final ObjectArrayList<VolumeBorder> borders = new ObjectArrayList<>();

    /// The network this volume is ticked by, or null while its chunk isn't linked. Set by [GasNetwork].
    @Nullable
    GasNetwork network;

    /// The [ChunkCoordIntPair#chunkXZ2Int] key of the chunk this volume's section is in, so the chunk can be marked
    /// modified when the gas changes, or [#NO_OWNER_CHUNK]. Kept as coordinates rather than the chunk itself, since a
    /// chunk references its world and the network must not keep unloaded worlds alive. Set by [GasNetwork].
    long ownerChunk = NO_OWNER_CHUNK;

    /// No chunk has these coordinates: it would need a Z of `Integer.MIN_VALUE`, far outside any world.
    static final long NO_OWNER_CHUNK = Long.MIN_VALUE;

    public GasVolume() {
        this(new GasMixture(0), new long[6][4]);
    }

    protected GasVolume(GasMixture mixture, long[][] sideMasks) {
        this.mixture = mixture;
        this.sideMasks = sideMasks;
    }

    /// A deep copy.
    @Contract(" -> new")
    public @NotNull GasVolume copy() {
        long[][] masksCopy = new long[sideMasks.length][];

        for (int i = 0; i < sideMasks.length; i++) {
            masksCopy[i] = sideMasks[i].clone();
        }

        return new GasVolume(mixture.copy(), masksCopy);
    }

    /// Makes sure this volume is ticked next tick. Call after changing its mixture from outside the gas tick, since a
    /// settled volume is otherwise skipped until a neighbour sends it gas.
    public void wake() {
        if (network != null) {
            network.wake(this);
        }
    }

    /// Marks the chunks holding this volume as modified, so they're saved with its new gas. Chunks that aren't loaded
    /// are skipped. Assumption: nothing else is using `provider` meanwhile; the gas tick calls this while the server
    /// thread waits for it.
    void markOwnersModified(@NotNull ChunkProviderServer provider) {
        markModified(provider, ownerChunk);
    }

    /// Marks the chunk with this key modified if it's loaded.
    static void markModified(@NotNull ChunkProviderServer provider, long chunkKey) {
        if (chunkKey == NO_OWNER_CHUNK) return;

        Chunk chunk = (Chunk) provider.loadedChunkHashMap.getValueByKey(chunkKey);

        if (chunk != null) {
            chunk.setChunkModified();
        }
    }

    /// Moves all of `stash`'s gas and energy into this volume, leaving it empty, and wakes the volume.
    public void absorb(@NotNull GasMixture stash) {
        long energy = stash.getEnergy();

        stash.transferFraction(mixture, 1);
        recordEnergy(energy);
        wake();
    }

    /// Takes up to `amount` micromoles of `gas` out of this volume, with the internal energy it carries, and wakes the
    /// volume. Returns them as a new detached mixture, so the energy goes with the gas rather than being lost.
    @Contract("_, _ -> new")
    public @NotNull GasMixture extract(@NotNull Gas gas, @Nonnegative long amount) {
        GasMixture stash = new GasMixture(0);

        mixture.transferSpecies(stash, gas, amount);
        recordEnergy(-stash.getEnergy());
        wake();

        return stash;
    }

    /// Takes `fraction` of everything in this volume, each gas and the energy alike, and wakes the volume. Returns it as
    /// a new detached mixture `litres` in size.
    @Contract("_, _ -> new")
    public @NotNull GasMixture extractFraction(double fraction, @Nonnegative long litres) {
        GasMixture stash = new GasMixture(litres);

        mixture.transferFraction(stash, fraction);
        recordEnergy(-stash.getEnergy());
        wake();

        return stash;
    }

    /// Records energy entering or leaving this volume from outside the gas tick in its network's ledger.
    void recordEnergy(long energy) {
        if (network != null) {
            network.recordEnergy(energy);
        }
    }

    public int getNeighbourCount() {
        return borders.size();
    }

    /// Whether any voxel on the given section face lets gas through.
    public boolean hasOpenSide(@NotNull ForgeDirection side) {
        for (long bits : sideMasks[side.ordinal()]) {
            if (bits != 0) return true;
        }

        return false;
    }

    /// The number of voxels on the given section face that let gas through.
    public int getOpenFaceCount(@NotNull ForgeDirection side) {
        int count = 0;

        for (long bits : sideMasks[side.ordinal()]) {
            count += Long.bitCount(bits);
        }

        return count;
    }

    /// Applies every border's flows for this tick to this volume. Only writes to this volume.
    public void applyBorderFlows() {
        for (int i = 0, bordersSize = borders.size(); i < bordersSize; i++) {
            VolumeBorder border = borders.get(i);
            border.applyTo(this);
        }
    }

    public int getSharedVoxelCount(GasVolume neighbour, ForgeDirection selfSide, ForgeDirection neighbourSide) {
        int count = 0;

        for (int i = 0; i < 4; i++) {
            long shared = neighbour.sideMasks[neighbourSide.ordinal()][i] & this.sideMasks[selfSide.ordinal()][i];

            count += Long.bitCount(shared);
        }

        return count;
    }
}
