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
}
