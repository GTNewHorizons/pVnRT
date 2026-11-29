package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

/// Finds the gas that something at a block exchanges with: the world volume at the block, or the open sky if the
/// block is in open sky. If the block can't hold gas, like a pipe filling its whole block, it's the gas in the open
/// blocks beside it instead, each counted by how many of those blocks it holds. Used for world links and for venting.
public final class BlockTargets {

    private static final ForgeDirection[] SIDES = {
        ForgeDirection.DOWN, ForgeDirection.UP, ForgeDirection.NORTH,
        ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.EAST
    };

    /// What gas is at a block: a linked world volume, the [SectionPos] of the open sky it's in, or null if it's solid,
    /// underground in a missing section, or not loaded.
    @FunctionalInterface
    interface GasAtBlock {

        @Nullable
        Object find(int x, int y, int z);
    }

    private final GasNetwork network;
    private final Atmosphere atmosphere;

    BlockTargets(@NotNull GasNetwork network, @NotNull Atmosphere atmosphere) {
        this.network = network;
        this.atmosphere = atmosphere;
    }

    /// The gas at the block, or failing that, the gas in each open block beside it, with how many of those blocks each
    /// holds. Keys are as [GasAtBlock] returns them; turn them into volumes with [#toVolume]. Empty if nothing is open.
    static @NotNull Object2IntOpenHashMap<Object> find(@NotNull GasAtBlock lookup, int x, int y, int z) {
        Object2IntOpenHashMap<Object> targets = new Object2IntOpenHashMap<>();
        Object own = lookup.find(x, y, z);

        if (own != null) {
            targets.put(own, 1);
            return targets;
        }

        for (ForgeDirection side : SIDES) {
            Object neighbour = lookup.find(x + side.offsetX, y + side.offsetY, z + side.offsetZ);

            if (neighbour != null) {
                targets.addTo(neighbour, 1);
            }
        }

        return targets;
    }

    /// Looks up blocks in the loaded world.
    @NotNull
    GasAtBlock inWorld(@NotNull ChunkProviderServer provider) {
        return (x, y, z) -> findInWorld(provider, x, y, z);
    }

    /// The volume for a key from [#find]: the world volume itself, or a new [SkyVolume] for open sky.
    @NotNull
    GasVolume toVolume(@NotNull Object target) {
        return target instanceof SectionPos sky
            ? new SkyVolume(atmosphere, sky.chunkX(), sky.sectionY(), sky.chunkZ())
            : (GasVolume) target;
    }

    /// See [GasAtBlock]. A chunk that's unloading counts as not loaded: it's still in the provider while its unload
    /// event runs, but [Chunk#onChunkUnload] has already cleared its loaded flag.
    private @Nullable Object findInWorld(ChunkProviderServer provider, int x, int y, int z) {
        Chunk chunk = Sections.getLoadedChunk(provider, x >> 4, z >> 4);

        if (chunk == null || !chunk.isChunkLoaded) return null;

        int sectionY = y >> 4;
        ExtendedBlockStorage ebs = Sections.getStorage(chunk, sectionY);

        if (ebs == null) {
            return Sections.isSky(chunk, sectionY) ? new SectionPos(x >> 4, sectionY, z >> 4) : null;
        }

        GasSection section = Sections.getSection(ebs);

        if (section == null) return null;

        int volumeId = section.voxelVolumeIds[Sections.getVoxelIndex(x, y, z)];

        if (volumeId == 0) return null;

        GasVolume volume = section.volumes.get(volumeId - 1);

        return volume.network == network ? volume : null;
    }
}
