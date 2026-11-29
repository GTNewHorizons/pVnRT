package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizons.pvnrt.api.GasAwareBlock;

public class SectionVolumeAllocator {

    private static final int NEG_Y = ForgeDirection.DOWN.flag;
    private static final int POS_Y = ForgeDirection.UP.flag;
    private static final int NEG_Z = ForgeDirection.NORTH.flag;
    private static final int POS_Z = ForgeDirection.SOUTH.flag;
    private static final int NEG_X = ForgeDirection.WEST.flag;
    private static final int POS_X = ForgeDirection.EAST.flag;

    private static final int X_STRIDE = 1;
    private static final int Z_STRIDE = 16;
    private static final int Y_STRIDE = 256;

    private static final int VOXEL_COUNT = 4096;
    /// Labels start at 1 so that a zeroed id array means "no label", matching [GasSection#voxelVolumeIds].
    private static final int NO_LABEL = 0;

    /// Scratch arrays reused between allocations, so allocating a section creates no garbage beyond its volumes. One set
    /// per thread, in case sections are ever allocated off the server thread.
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    /// None of these need clearing between uses: every entry that's read is written earlier in the same allocation.
    private static final class Scratch {

        final int[] masks = new int[VOXEL_COUNT];
        final int[] blockVolumes = new int[VOXEL_COUNT];
        /// Union-find parents, indexed by label. A label's entry is written when the label is created.
        final int[] parents = new int[VOXEL_COUNT + 1];
    }

    /// Splits a section into gas volumes: groups of voxels that gas can flow between. Assumption: `section` holds no
    /// volumes yet, so its voxel ids are all 0.
    public static void allocateVolumes(World world, int ebsX, int ebsY, int ebsZ, ExtendedBlockStorage ebs, GasSection section) {
        Scratch scratch = SCRATCH.get();

        readVoxels(world, ebsX, ebsY, ebsZ, ebs, scratch.masks, scratch.blockVolumes);
        labelVoxels(section.voxelVolumeIds, scratch.parents, scratch.masks, scratch.blockVolumes);
        buildVolumes(section, scratch.parents, scratch.masks, scratch.blockVolumes);
    }

    /// Fills `masks` and `blockVolumes` for every voxel.
    private static void readVoxels(World world, int ebsX, int ebsY, int ebsZ, ExtendedBlockStorage ebs, int[] masks,
                                   int[] blockVolumes) {
        int blockX = ebsX << 4;
        int blockY = ebsY << 4;
        int blockZ = ebsZ << 4;

        for (int rY = 0; rY < 16; rY++) {
            for (int rZ = 0; rZ < 16; rZ++) {
                for (int rX = 0; rX < 16; rX++) {
                    Block block = ebs.getBlockByExtId(rX, rY, rZ);
                    int meta = ebs.getExtBlockMetadata(rX, rY, rZ);
                    int index = index(rX, rY, rZ);

                    blockVolumes[index] = ((GasAwareBlock) block).pvnrt$getBlockVolume(world, blockX + rX, blockY + rY, blockZ + rZ, meta);
                    masks[index] = ((GasAwareBlock) block).pvnrt$getGasFlowMask(world, blockX + rX, blockY + rY, blockZ + rZ, meta);
                }
            }
        }
    }

    /// Gives every voxel that can hold gas a label shared by exactly the voxels it's connected to, writing them into
    /// `labels`. Voxels with no volume keep [#NO_LABEL] and connect to nothing. Scans in index order, so each voxel's -X,
    /// -Z and -Y neighbours are already labelled; when a voxel joins groups with different labels, a union-find merges
    /// them. Afterwards every label is its group's root. Labels are arbitrary ints up to [#VOXEL_COUNT], not volume ids.
    /// Requirement: `labels` is all [#NO_LABEL].
    private static void labelVoxels(short[] labels, int[] parents, int[] masks, int[] blockVolumes) {
        int nextLabel = 1;

        for (int index = 0; index < VOXEL_COUNT; index++) {
            if (blockVolumes[index] == 0) continue;

            int mask = masks[index];
            int label = NO_LABEL;

            if (x(index) > 0 && negX(mask) && posX(masks[index - X_STRIDE]) && labels[index - X_STRIDE] != NO_LABEL) {
                label = join(parents, label, labels[index - X_STRIDE]);
            }

            if (z(index) > 0 && negZ(mask) && posZ(masks[index - Z_STRIDE]) && labels[index - Z_STRIDE] != NO_LABEL) {
                label = join(parents, label, labels[index - Z_STRIDE]);
            }

            if (y(index) > 0 && negY(mask) && posY(masks[index - Y_STRIDE]) && labels[index - Y_STRIDE] != NO_LABEL) {
                label = join(parents, label, labels[index - Y_STRIDE]);
            }

            if (label == NO_LABEL) {
                label = nextLabel++;
                parents[label] = label;
            }

            labels[index] = (short) label;
        }

        for (int index = 0; index < VOXEL_COUNT; index++) {
            if (labels[index] != NO_LABEL) {
                labels[index] = (short) find(parents, labels[index]);
            }
        }
    }

    /// Merges `neighbour`'s group into `label`'s, or adopts `neighbour`'s if `label` is unset. Returns the merged
    /// group's root label.
    private static int join(int[] parents, int label, int neighbour) {
        int neighbourRoot = find(parents, neighbour);

        if (label == NO_LABEL) return neighbourRoot;

        int root = find(parents, label);

        parents[neighbourRoot] = root;

        return root;
    }

    private static int find(int[] parents, int label) {
        while (parents[label] != label) {
            parents[label] = parents[parents[label]];
            label = parents[label];
        }

        return label;
    }

    /// Creates one [GasVolume] per distinct label, numbering them from 1 in scan order, and replaces each voxel's label
    /// with its volume id in place. Unlabelled voxels keep volume id 0. Requirement: every label is its group's root.
    private static void buildVolumes(GasSection section, int[] parents, int[] masks, int[] blockVolumes) {
        short[] ids = section.voxelVolumeIds;

        for (int index = 0; index < VOXEL_COUNT; index++) {
            int label = ids[index];

            if (label == NO_LABEL) continue;

            int volumeId = getVolumeId(section, parents, label);
            GasVolume volume = section.volumes.get(volumeId - 1);

            ids[index] = (short) volumeId;

            volume.mixture.setVolume(volume.mixture.getVolume() + blockVolumes[index]);

            addSideBits(volume, masks[index], x(index), y(index), z(index));
        }
    }

    /// The volume id for a root label, creating the volume the first time the label is seen. A root's parent is itself
    /// (positive) until it's given a volume; after that the entry holds the negated volume id.
    private static int getVolumeId(GasSection section, int[] parents, int label) {
        int entry = parents[label];

        if (entry < 0) return -entry;

        section.volumes.add(new GasVolume());

        int volumeId = section.volumes.size();

        parents[label] = -volumeId;

        return volumeId;
    }

    /// Marks the voxel on each section face that gas can flow through.
    private static void addSideBits(GasVolume volume, int mask, int x, int y, int z) {
        if (x == 0 && negX(mask)) setSideBit(volume, ForgeDirection.WEST, x, y, z);
        if (x == 15 && posX(mask)) setSideBit(volume, ForgeDirection.EAST, x, y, z);
        if (y == 0 && negY(mask)) setSideBit(volume, ForgeDirection.DOWN, x, y, z);
        if (y == 15 && posY(mask)) setSideBit(volume, ForgeDirection.UP, x, y, z);
        if (z == 0 && negZ(mask)) setSideBit(volume, ForgeDirection.NORTH, x, y, z);
        if (z == 15 && posZ(mask)) setSideBit(volume, ForgeDirection.SOUTH, x, y, z);
    }

    private static void setSideBit(GasVolume volume, ForgeDirection side, int x, int y, int z) {
        int bit = bitIndex(side, x, y, z);

        volume.sideMasks[side.ordinal()][bit >> 6] |= 1L << (bit & 63);
    }

    private static boolean negY(int mask) {
        return (mask & NEG_Y) != 0;
    }

    private static boolean posY(int mask) {
        return (mask & POS_Y) != 0;
    }

    private static boolean negZ(int mask) {
        return (mask & NEG_Z) != 0;
    }

    private static boolean posZ(int mask) {
        return (mask & POS_Z) != 0;
    }

    private static boolean negX(int mask) {
        return (mask & NEG_X) != 0;
    }

    private static boolean posX(int mask) {
        return (mask & POS_X) != 0;
    }

    private static int index(int x, int y, int z) {
        return (y & 0xF) << 8 | (z & 0xF) << 4 | x;
    }

    private static int x(int index) {
        return index & 0xF;
    }

    private static int y(int index) {
        return index >> 8;
    }

    private static int z(int index) {
        return (index >> 4) & 0xF;
    }

    private static int bitIndex(ForgeDirection dir, int x, int y, int z) {
        return switch (dir) {
            case DOWN, UP -> z << 4 | x;
            case NORTH, SOUTH -> y << 4 | x;
            case WEST, EAST -> y << 4 | z;
            case UNKNOWN -> 0;
        };
    }
}
