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
import it.unimi.dsi.fastutil.ints.IntSet;

/// Rebuilds the gas volumes of sections whose blocks changed, keeping their gas.
///
/// Each old volume's gas is shared among the new volumes that overlap it, in proportion to how many of its voxels each
/// one holds, so a room split by a new wall keeps the same pressure and temperature on both sides. Gas in voxels that
/// were filled in is squeezed into the rest of its volume, raising its pressure; voxels that were opened up start
/// empty, so neighbouring gas rushes in. A section that's new, because a block was placed somewhere Minecraft had no
/// section, starts full of the world's air.
public final class SectionRebuilder {

    private SectionRebuilder() { }

    /// Rebuilds the given sections of one chunk and relinks them. If any of them is new, the column's highest section
    /// may have changed, which changes which missing sections count as sky, so the whole chunk is relinked instead.
    /// Requirement: called on the server thread outside the gas tick, for a loaded, linked chunk.
    public static void rebuild(@NotNull GasNetwork network, @NotNull Atmosphere atmosphere, @NotNull WorldServer world,
                               @NotNull Chunk chunk, @NotNull IntSet sectionYs) {
        boolean relinkChunk = hasNewSection(chunk, sectionYs);

        if (relinkChunk) {
            ChunkLinker.unlink(network, world.theChunkProviderServer, chunk);
        }

        for (int y : sectionYs) {
            ExtendedBlockStorage ebs = Sections.getStorage(chunk, y);

            if (ebs == null) continue;

            GasSection old = Sections.getSection(ebs);

            if (!relinkChunk && old != null) {
                network.removeSection(old);
            }

            GasSection rebuilt = rebuildSection(world, atmosphere, chunk, y, ebs, old);

            ((GasEBSExt) ebs).pvnrt$setGasSection(rebuilt);

            if (!relinkChunk) {
                ChunkLinker.linkSection(network, atmosphere, world.theChunkProviderServer, chunk, y, rebuilt);
            }
        }

        if (relinkChunk) {
            ChunkLinker.link(network, atmosphere, world.theChunkProviderServer, chunk);
        }
    }

    /// Whether any of the sections has blocks but no gas section yet.
    private static boolean hasNewSection(Chunk chunk, IntSet sectionYs) {
        for (int y : sectionYs) {
            ExtendedBlockStorage ebs = Sections.getStorage(chunk, y);

            if (ebs != null && Sections.getSection(ebs) == null) return true;
        }

        return false;
    }

    private static GasSection rebuildSection(WorldServer world, Atmosphere atmosphere, Chunk chunk, int y,
                                             ExtendedBlockStorage ebs, @Nullable GasSection old) {
        GasSection rebuilt = new GasSection();

        SectionVolumeAllocator.allocateVolumes(world, chunk.xPosition, y, chunk.zPosition, ebs, rebuilt);

        if (old == null) {
            rebuilt.fillWithAir(atmosphere, new SectionPos(chunk.xPosition, y, chunk.zPosition));
        } else {
            redistribute(old, rebuilt);
        }

        return rebuilt;
    }

    /// Moves the old section's gas into the rebuilt one. See the class docs for how it's shared out. An old volume whose
    /// voxels have all been filled in loses its gas.
    static void redistribute(@NotNull GasSection old, @NotNull GasSection rebuilt) {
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

        for (int i = 0; i < overlaps.length; i++) {
            if (overlaps[i] != null) {
                shareOut(old.volumes.get(i).mixture, overlaps[i], keptVoxels[i], rebuilt);
            }
        }

        rebuilt.storedGas.addAll(old.storedGas);
        rebuilt.placeStoredGas();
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
