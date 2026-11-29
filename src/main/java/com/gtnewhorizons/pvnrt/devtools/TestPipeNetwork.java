package com.gtnewhorizons.pvnrt.devtools;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.api.GasWorld;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

/// A connected group of test pipes sharing one volume, standing in for a factory network.
///
/// Whenever a pipe joins or leaves, every network it touches is dissolved, each pipe taking its share of the gas into
/// its stash, and the pipes are regrouped from scratch, each new network taking its pipes' stashes back in. That's
/// slow for big networks but simple, and gas is conserved however the pipes are rearranged. Adjacent test fans are
/// relinked afterwards, since the volumes they were linked to are gone.
final class TestPipeNetwork {

    final IGasVolume volume;
    private final List<TileTestPipe> pipes;

    private TestPipeNetwork(IGasVolume volume, List<TileTestPipe> pipes) {
        this.volume = volume;
        this.pipes = pipes;
    }

    /// The number of pipes.
    int size() {
        return pipes.size();
    }

    /// Requirement: `pipe` has just been marked joined.
    static void join(@NotNull TileTestPipe pipe) {
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            TileTestPipe neighbour = getJoinedPipe(pipe.getWorldObj(), pipe.xCoord + side.offsetX,
                pipe.yCoord + side.offsetY, pipe.zCoord + side.offsetZ);

            if (neighbour != null && neighbour.network != null) {
                neighbour.network.dissolve();
            }
        }

        form(pipe);
    }

    /// Requirement: `pipe` has just been marked not joined. Afterwards its share of the gas is in its stash.
    static void leave(@NotNull TileTestPipe pipe) {
        TestPipeNetwork network = pipe.network;

        if (network == null) return;

        network.dissolve();

        for (TileTestPipe remaining : network.pipes) {
            if (remaining.isJoined() && remaining.network == null) {
                form(remaining);
            }
        }
    }

    /// Hands each pipe its share of the gas and removes the volume.
    private void dissolve() {
        for (TileTestPipe pipe : pipes) {
            pipe.removeLinks();
            pipe.setStash(volume.splitOff(TileTestPipe.INTERNAL_LITRES));
            volume.removeOwner(pipe.xCoord, pipe.zCoord);
            pipe.network = null;
        }

        volume.remove();
        relinkFans(pipes);
    }

    /// Groups the joined pipes connected to `start` into a new network, taking in their stashes.
    private static void form(TileTestPipe start) {
        World world = start.getWorldObj();
        List<TileTestPipe> pipes = findConnected(start);
        IGasVolume volume = GasWorld.get(world).createVolume(0);
        TestPipeNetwork network = new TestPipeNetwork(volume, pipes);

        for (TileTestPipe pipe : pipes) {
            volume.absorb(pipe.takeStash(), TileTestPipe.INTERNAL_LITRES);
            volume.addOwner(pipe.xCoord, pipe.zCoord);
            pipe.network = network;
        }

        for (TileTestPipe pipe : pipes) {
            pipe.attachLinks(volume);
        }

        relinkFans(pipes);
    }

    private static List<TileTestPipe> findConnected(TileTestPipe start) {
        List<TileTestPipe> found = new ArrayList<>();
        ArrayDeque<TileTestPipe> queue = new ArrayDeque<>();

        queue.add(start);
        found.add(start);

        while (!queue.isEmpty()) {
            TileTestPipe pipe = queue.poll();

            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                TileTestPipe neighbour = getJoinedPipe(pipe.getWorldObj(), pipe.xCoord + side.offsetX,
                    pipe.yCoord + side.offsetY, pipe.zCoord + side.offsetZ);

                if (neighbour != null && !found.contains(neighbour)) {
                    found.add(neighbour);
                    queue.add(neighbour);
                }
            }
        }

        return found;
    }

    private static void relinkFans(List<TileTestPipe> pipes) {
        for (TileTestPipe pipe : pipes) {
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                TileEntity neighbour = getLoadedTile(pipe.getWorldObj(), pipe.xCoord + side.offsetX,
                    pipe.yCoord + side.offsetY, pipe.zCoord + side.offsetZ);

                if (neighbour instanceof TileTestFan fan) {
                    fan.relink();
                }
            }
        }
    }

    /// The joined test pipe at a position, or null. Never loads a chunk.
    static @Nullable TileTestPipe getJoinedPipe(World world, int x, int y, int z) {
        return getLoadedTile(world, x, y, z) instanceof TileTestPipe pipe && pipe.isJoined() ? pipe : null;
    }

    private static @Nullable TileEntity getLoadedTile(World world, int x, int y, int z) {
        return world.blockExists(x, y, z) ? world.getTileEntity(x, y, z) : null;
    }
}
