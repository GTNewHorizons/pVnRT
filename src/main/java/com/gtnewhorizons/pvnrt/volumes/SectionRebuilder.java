package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// Rebuilds the gas volumes of sections whose blocks changed, keeping their gas.
///
/// Each old volume's gas is shared among the new volumes that overlap it, in proportion to how many of its voxels each
/// one holds, so a room split by a new wall keeps the same pressure and temperature on both sides. Gas in voxels that
/// were filled in is squeezed into the rest of its volume, raising its pressure; voxels that were opened up start
/// empty, so neighbouring gas rushes in. A volume filled in completely has its gas vented at its old block, into the
/// gas beside it, once the section is linked again. A section that's new, because a block was placed somewhere
/// Minecraft had no section, starts full of the world's air.
///
/// A rebuild that would join volumes at very different pressures is held instead, so the gas rushes through the gap;
/// see [PressureHolds].
public final class SectionRebuilder {

    private SectionRebuilder() { }

    /// Rebuilds the given sections of one chunk and relinks them, returning the Ys of the sections that were held
    /// instead. If any of them is new, the column's highest section may have changed, which changes which missing
    /// sections count as sky, so the whole chunk is relinked instead, and nothing is held. Requirement: called on the
    /// server thread outside the gas tick, for a loaded, linked chunk.
    public static @NotNull IntSet rebuild(@NotNull GasWorldState state, @NotNull WorldServer world,
                                          @NotNull Chunk chunk, @NotNull IntSet sectionYs) {
        boolean relinkChunk = hasNewSection(chunk, sectionYs);
        ObjectArrayList<DisplacedGas> displaced = new ObjectArrayList<>();
        IntOpenHashSet held = new IntOpenHashSet();

        if (relinkChunk) {
            ChunkLinker.unlink(state, world.theChunkProviderServer, chunk);
        }

        for (int y : sectionYs) {
            ExtendedBlockStorage ebs = Sections.getStorage(chunk, y);

            if (ebs == null) continue;

            GasSection old = Sections.getSection(ebs);
            SectionPos position = new SectionPos(chunk.xPosition, y, chunk.zPosition);
            GasSection rebuilt = new GasSection();

            SectionVolumeAllocator.allocateVolumes(world, chunk.xPosition, y, chunk.zPosition, ebs, rebuilt);

            if (!relinkChunk && old != null) {
                ObjectArrayList<PressureHolds.Split> splits = PressureHolds.findSplits(old, rebuilt);

                if (!splits.isEmpty()) {
                    PressureHolds.hold(state.network, old, position, splits);
                    held.add(y);
                    continue;
                }

                state.network.removeSection(old);
            }

            fill(rebuilt, state.atmosphere, position, old, displaced);

            ((GasEBSExt) ebs).pvnrt$setGasSection(rebuilt);

            if (!relinkChunk) {
                ChunkLinker.linkSection(state, world.theChunkProviderServer, chunk, y, rebuilt);
            }
        }

        if (relinkChunk) {
            ChunkLinker.link(state, world.theChunkProviderServer, chunk);
        }

        for (DisplacedGas gas : displaced) {
            state.vent(world.theChunkProviderServer, gas.x(), gas.y(), gas.z(), gas.mixture());
        }

        return held;
    }

    /// Gas from a volume whose blocks were all filled in, and one of the blocks it was in.
    record DisplacedGas(int x, int y, int z, @NotNull GasMixture mixture) {}

    /// Whether any of the sections has blocks but no gas section yet.
    private static boolean hasNewSection(Chunk chunk, IntSet sectionYs) {
        for (int y : sectionYs) {
            ExtendedBlockStorage ebs = Sections.getStorage(chunk, y);

            if (ebs != null && Sections.getSection(ebs) == null) return true;
        }

        return false;
    }

    /// Fills a freshly allocated section: with the world's air if it's new, or with the old section's gas otherwise.
    private static void fill(GasSection rebuilt, Atmosphere atmosphere, SectionPos position, @Nullable GasSection old,
                             ObjectArrayList<DisplacedGas> displaced) {
        if (old == null) {
            rebuilt.fillWithAir(atmosphere, position);
            return;
        }

        for (GasSection.StoredGas stored : redistribute(old, rebuilt)) {
            int voxel = stored.voxel();

            displaced.add(new DisplacedGas(position.chunkX() * 16 + (voxel & 15), position.sectionY() * 16 + (voxel >> 8),
                position.chunkZ() * 16 + (voxel >> 4 & 15), stored.mixture()));
        }
    }

    /// Moves the old section's gas into the rebuilt one. See the class docs for how it's shared out. Returns the gas of
    /// old volumes whose voxels have all been filled in, each with one of the voxels it was in, for the caller to vent.
    static @NotNull ObjectArrayList<GasSection.StoredGas> redistribute(@NotNull GasSection old,
                                                                     @NotNull GasSection rebuilt) {
        Int2IntOpenHashMap[] overlaps = new Int2IntOpenHashMap[old.volumes.size()];
        int[] keptVoxels = new int[old.volumes.size()];

        for (int voxel = 0; voxel < old.voxelVolumeIds.length; voxel++) {
            int oldId = old.voxelVolumeIds[voxel];
            int newId = rebuilt.voxelVolumeIds[voxel];

            if (oldId == 0 || newId == 0) continue;

            if (overlaps[oldId - 1] == null) {
                overlaps[oldId - 1] = new Int2IntOpenHashMap();
            }

            overlaps[oldId - 1].addTo(newId, 1);
            keptVoxels[oldId - 1]++;
        }

        ObjectArrayList<GasSection.StoredGas> displaced = new ObjectArrayList<>();
        short[] voxels = old.findVoxelPerVolume();

        for (int i = 0; i < overlaps.length; i++) {
            GasMixture mixture = old.volumes.get(i).mixture;

            if (overlaps[i] != null) {
                shareOut(mixture, overlaps[i], keptVoxels[i], rebuilt);
            } else if (!mixture.isEmpty()) {
                displaced.add(new GasSection.StoredGas(voxels[i], mixture));
            }
        }

        rebuilt.storedGas.addAll(old.storedGas);
        rebuilt.placeStoredGas();

        return displaced;
    }

    /// Moves `source` into the new volumes it overlaps, each getting its share of `keptVoxels`. Each transfer takes a
    /// fraction of what's left, so the last one takes everything and nothing is lost to rounding.
    private static void shareOut(GasMixture source, Int2IntOpenHashMap overlaps, int keptVoxels, GasSection rebuilt) {
        int remaining = keptVoxels;

        for (Int2IntMap.Entry overlap : overlaps.int2IntEntrySet()) {
            GasMixture target = rebuilt.volumes.get(overlap.getIntKey() - 1).mixture;

            source.transferFraction(target, (double) overlap.getIntValue() / remaining);
            remaining -= overlap.getIntValue();
        }
    }
}
