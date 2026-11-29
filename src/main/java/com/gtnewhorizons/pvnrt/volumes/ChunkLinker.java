package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;

/// Adds chunks to a [GasNetwork] as they load and removes them as they unload.
///
/// A loading chunk links its sections to the sections above them, to loaded neighbouring chunks, and to any open sky
/// next to them. Its neighbours' sections are then linked to open sky in the new chunk, which counted as a wall while
/// it was unloaded. Unloaded chunks and missing sections below ground act as walls. Afterwards, world links near the
/// chunk are re-resolved, since the gas they reach may have changed.
public final class ChunkLinker {

    private ChunkLinker() { }

    private static final ForgeDirection[] HORIZONTAL = {
        ForgeDirection.EAST, ForgeDirection.WEST, ForgeDirection.SOUTH, ForgeDirection.NORTH
    };

    /// Requirement: the chunk's sections have been allocated, and it isn't already linked.
    public static void link(@NotNull GasWorldState state, @NotNull ChunkProviderServer provider, @NotNull Chunk chunk) {
        GasNetwork network = state.network;
        Atmosphere atmosphere = state.atmosphere;
        ExtendedBlockStorage[] column = chunk.getBlockStorageArray();

        for (ExtendedBlockStorage ebs : column) {
            GasSection section = Sections.getSection(ebs);

            if (section != null) {
                network.addSection(section, chunk.xPosition, chunk.zPosition);
            }
        }

        for (int y = 0; y < column.length; y++) {
            GasSection section = Sections.getSection(column[y]);

            if (section == null) continue;

            SectionPos position = new SectionPos(chunk.xPosition, y, chunk.zPosition);

            linkTo(network, atmosphere, section, position, chunk, y + 1, ForgeDirection.UP);

            for (ForgeDirection side : HORIZONTAL) {
                linkTo(network, atmosphere, section, position, getNeighbour(provider, chunk, side), y, side);
            }
        }

        for (ForgeDirection side : HORIZONTAL) {
            Chunk neighbour = getNeighbour(provider, chunk, side);

            if (neighbour != null) {
                linkSkyFacing(network, atmosphere, neighbour, chunk, side.getOpposite());
            }
        }

        state.worldLinks.resolveAround(provider, chunk.xPosition, chunk.zPosition);
    }

    /// Adds one section to the network and links it to everything around it: the sections above, below and beside it,
    /// and any open sky. Requirement: the section isn't linked, its chunk is loaded, and its neighbours are linked.
    public static void linkSection(@NotNull GasWorldState state, @NotNull ChunkProviderServer provider,
                                   @NotNull Chunk chunk, int y, @NotNull GasSection section) {
        GasNetwork network = state.network;
        Atmosphere atmosphere = state.atmosphere;
        SectionPos position = new SectionPos(chunk.xPosition, y, chunk.zPosition);

        network.addSection(section, chunk.xPosition, chunk.zPosition);

        linkTo(network, atmosphere, section, position, chunk, y + 1, ForgeDirection.UP);
        linkTo(network, atmosphere, section, position, chunk, y - 1, ForgeDirection.DOWN);

        for (ForgeDirection side : HORIZONTAL) {
            linkTo(network, atmosphere, section, position, getNeighbour(provider, chunk, side), y, side);
        }

        state.worldLinks.resolveAround(provider, chunk.xPosition, y, chunk.zPosition);
    }

    /// Requirement: the chunk was linked with [#link] and its sections haven't been reallocated since.
    public static void unlink(@NotNull GasWorldState state, @NotNull ChunkProviderServer provider,
                              @NotNull Chunk chunk) {
        GasNetwork network = state.network;

        for (ExtendedBlockStorage ebs : chunk.getBlockStorageArray()) {
            GasSection section = Sections.getSection(ebs);

            if (section != null) {
                network.removeSection(section);
            }
        }

        for (ForgeDirection side : HORIZONTAL) {
            Chunk neighbour = getNeighbour(provider, chunk, side);

            if (neighbour != null) {
                unlinkSkyIn(network, neighbour, chunk);
            }
        }

        state.worldLinks.resolveAround(provider, chunk.xPosition, chunk.zPosition);
    }

    /// Links `section`, at `position`, to whatever is at `y` in `chunk`: its volumes if it's a section, or the sky if
    /// it's open sky.
    private static void linkTo(GasNetwork network, Atmosphere atmosphere, GasSection section, SectionPos position,
                               @Nullable Chunk chunk, int y, ForgeDirection side) {
        if (chunk == null) return;

        ExtendedBlockStorage ebs = Sections.getStorage(chunk, y);

        if (ebs != null) {
            GasSection other = Sections.getSection(ebs);

            if (other != null) {
                SectionAdjacency.link(network, section, position, other, side);
            }
        } else if (Sections.isSky(chunk, y)) {
            SkyVolume sky = new SkyVolume(atmosphere, chunk.xPosition, y, chunk.zPosition);

            SectionAdjacency.linkSky(network, section, position, sky, side);
        }
    }

    /// Links `neighbour`'s sections to open sky beside them in `chunk`. `side` points from `neighbour` to `chunk`.
    private static void linkSkyFacing(GasNetwork network, Atmosphere atmosphere, Chunk neighbour, Chunk chunk,
                                      ForgeDirection side) {
        ExtendedBlockStorage[] column = neighbour.getBlockStorageArray();

        for (int y = 0; y < column.length; y++) {
            GasSection section = Sections.getSection(column[y]);

            if (section != null && Sections.getStorage(chunk, y) == null && Sections.isSky(chunk, y)) {
                SectionPos position = new SectionPos(neighbour.xPosition, y, neighbour.zPosition);
                SkyVolume sky = new SkyVolume(atmosphere, chunk.xPosition, y, chunk.zPosition);

                SectionAdjacency.linkSky(network, section, position, sky, side);
            }
        }
    }

    /// Removes `neighbour`'s borders with sky in `chunk`.
    private static void unlinkSkyIn(GasNetwork network, Chunk neighbour, Chunk chunk) {
        for (ExtendedBlockStorage ebs : neighbour.getBlockStorageArray()) {
            GasSection section = Sections.getSection(ebs);

            if (section == null) continue;

            for (GasVolume volume : section.volumes) {
                for (int i = volume.borders.size() - 1; i >= 0; i--) {
                    VolumeBorder border = volume.borders.get(i);

                    if (border.getSecond() instanceof SkyVolume sky && sky.isInChunk(chunk.xPosition, chunk.zPosition)) {
                        network.removeBorder(border);
                    }
                }
            }
        }
    }

    private static @Nullable Chunk getNeighbour(ChunkProviderServer provider, Chunk chunk, ForgeDirection side) {
        return Sections.getLoadedChunk(provider, chunk.xPosition + side.offsetX, chunk.zPosition + side.offsetZ);
    }
}
