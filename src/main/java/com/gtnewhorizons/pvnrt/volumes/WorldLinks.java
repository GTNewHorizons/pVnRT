package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// One world's links between attached volumes and the world gas at a block.
///
/// A link resolves to whatever gas [BlockTargets] finds at its block, shared between several world volumes when the
/// block itself can't hold gas. A link with nothing open around it, or whose chunk isn't loaded, has no borders until
/// that changes.
///
/// Links are indexed by chunk and re-resolved whenever a chunk or section near them is linked, rebuilt or unlinked:
/// those in the same chunk and the four beside it, since a link can reach a block across a chunk's edge.
///
/// Not thread safe. Only used on the server thread outside the gas tick.
public class WorldLinks {

    private static final ForgeDirection[] HORIZONTAL = {
        ForgeDirection.NORTH, ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.EAST
    };

    private final GasNetwork network;
    private final BlockTargets targets;
    private final Long2ObjectOpenHashMap<ObjectArrayList<WorldLink>> linksByChunk = new Long2ObjectOpenHashMap<>();

    public WorldLinks(@NotNull GasNetwork network, @NotNull BlockTargets targets) {
        this.network = network;
        this.targets = targets;
    }

    /// Links `volume` to the world gas at a block, resolving it straight away. `worldIsFirst` puts the world on the
    /// first side, which matters for pumps: the first side is the inlet.
    public @NotNull WorldLink add(@NotNull ChunkProviderServer provider, @NotNull AttachedVolume volume, int x, int y,
                                  int z, @NotNull LinkSpec spec, boolean worldIsFirst) {
        return add(targets.inWorld(provider), volume, x, y, z, spec, worldIsFirst);
    }

    /// [#add], finding the gas at blocks with `lookup`. Package-private so tests can supply a world.
    @NotNull
    WorldLink add(@NotNull BlockTargets.GasAtBlock lookup, @NotNull AttachedVolume volume, int x, int y, int z,
                  @NotNull LinkSpec spec, boolean worldIsFirst) {
        WorldLink link = new WorldLink(volume, x, y, z, spec, worldIsFirst);

        linksByChunk.computeIfAbsent(chunkKey(x >> 4, z >> 4), key -> new ObjectArrayList<>()).add(link);

        resolve(lookup, link);

        return link;
    }

    /// Removes a link and its borders.
    public void remove(@NotNull WorldLink link) {
        long key = chunkKey(link.getX() >> 4, link.getZ() >> 4);
        ObjectArrayList<WorldLink> links = linksByChunk.get(key);

        if (links != null && links.remove(link) && links.isEmpty()) {
            linksByChunk.remove(key);
        }

        removeBorders(link);
    }

    /// Changes what kind of link this is, and re-resolves it.
    public void setSpec(@NotNull ChunkProviderServer provider, @NotNull WorldLink link, @NotNull LinkSpec spec) {
        link.setSpec(spec);
        resolve(targets.inWorld(provider), link);
    }

    /// Re-resolves the links that could reach into the chunk: those in it and in the four chunks beside it.
    public void resolveAround(@NotNull ChunkProviderServer provider, int chunkX, int chunkZ) {
        resolveIn(provider, chunkX, chunkZ, Integer.MIN_VALUE, Integer.MAX_VALUE);

        for (ForgeDirection side : HORIZONTAL) {
            resolveIn(provider, chunkX + side.offsetX, chunkZ + side.offsetZ, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
    }

    /// Re-resolves the links that could reach into one section: those within one section of it, in its chunk and the
    /// four chunks beside it.
    public void resolveAround(@NotNull ChunkProviderServer provider, int chunkX, int sectionY, int chunkZ) {
        resolveIn(provider, chunkX, chunkZ, sectionY - 1, sectionY + 1);

        for (ForgeDirection side : HORIZONTAL) {
            resolveIn(provider, chunkX + side.offsetX, chunkZ + side.offsetZ, sectionY, sectionY);
        }
    }

    private void resolveIn(ChunkProviderServer provider, int chunkX, int chunkZ, int minSectionY, int maxSectionY) {
        ObjectArrayList<WorldLink> links = linksByChunk.get(chunkKey(chunkX, chunkZ));

        if (links == null) return;

        BlockTargets.GasAtBlock lookup = targets.inWorld(provider);

        for (WorldLink link : links) {
            int sectionY = link.getY() >> 4;

            if (sectionY >= minSectionY && sectionY <= maxSectionY) {
                resolve(lookup, link);
            }
        }
    }

    /// Replaces the link's borders with ones to whatever gas is at or around its block now. Package-private so tests
    /// can supply a world.
    void resolve(@NotNull BlockTargets.GasAtBlock lookup, @NotNull WorldLink link) {
        removeBorders(link);

        if (link.getVolume().network != network) return;

        Object2IntOpenHashMap<Object> found = BlockTargets.find(lookup, link.getX(), link.getY(), link.getZ());
        int total = 0;

        for (int count : found.values()) {
            total += count;
        }

        for (Object2IntMap.Entry<Object> target : found.object2IntEntrySet()) {
            GasVolume world = targets.toVolume(target.getKey());
            BorderPhysics physics = link.getSpec().create((double) target.getIntValue() / total);

            link.borders.add(link.isWorldFirst()
                ? network.addBorder(world, link.getVolume(), physics, null, null)
                : network.addBorder(link.getVolume(), world, physics, null, null));
        }
    }

    private void removeBorders(WorldLink link) {
        for (VolumeBorder border : link.borders) {
            network.removeBorder(border);
        }

        link.borders.clear();
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ);
    }
}
