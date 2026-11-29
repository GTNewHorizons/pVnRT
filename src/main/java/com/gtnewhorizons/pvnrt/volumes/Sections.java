package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Looks up loaded chunks and their gas sections without ever loading anything.
public final class Sections {

    private Sections() { }

    /// The chunk at these chunk coordinates, or null if it isn't loaded.
    public static @Nullable Chunk getLoadedChunk(@NotNull ChunkProviderServer provider, int chunkX, int chunkZ) {
        return (Chunk) provider.loadedChunkHashMap.getValueByKey(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ));
    }

    /// The chunk's section at `sectionY`, or null if it's missing or outside the chunk's height.
    public static @Nullable ExtendedBlockStorage getStorage(@NotNull Chunk chunk, int sectionY) {
        ExtendedBlockStorage[] column = chunk.getBlockStorageArray();

        return sectionY >= 0 && sectionY < column.length ? column[sectionY] : null;
    }

    public static @Nullable GasSection getSection(@Nullable ExtendedBlockStorage ebs) {
        return ebs == null ? null : ((GasEBSExt) ebs).pvnrt$getGasSection();
    }

    /// The volume holding the voxel at these block coordinates, or null if its chunk isn't loaded, its section has no
    /// volumes, or the voxel can't hold gas.
    public static @Nullable GasVolume getVolume(@NotNull ChunkProviderServer provider, int x, int y, int z) {
        Chunk chunk = getLoadedChunk(provider, x >> 4, z >> 4);

        if (chunk == null) return null;

        GasSection section = getSection(getStorage(chunk, y >> 4));

        if (section == null) return null;

        int volumeId = section.voxelVolumeIds[(y & 15) << 8 | (z & 15) << 4 | (x & 15)];

        return volumeId == 0 ? null : section.volumes.get(volumeId - 1);
    }
}
