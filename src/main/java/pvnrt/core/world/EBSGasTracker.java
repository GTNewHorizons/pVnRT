package pvnrt.core.world;

import java.util.HashSet;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidBlock;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3ic;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import pvnrt.block.GasAwareBlock;
import pvnrt.core.data.BooleanArray3D;
import pvnrt.core.data.ByteArray3D;
import pvnrt.gradient.GradientBuffer;
import pvnrt.gradient.GradientTracker;
import pvnrt.gradient.GradientUpdate;
import pvnrt.rust.VoxelPatchBuffer;

public class EBSGasTracker implements Cloneable {

    private static final int RANGE = 4;
    private static final int FULLY_OCCLUDED = 0b11_1111;

    private final World world;
    private final int ebsX, ebsY, ebsZ;

    /// Blocks that want to have [GasAwareBlock#doGasTick(World, int, int, int, EBSGasTracker, GradientBuffer)] called.
    private BooleanArray3D tickingBlocks = new BooleanArray3D(16, 16, 16);

    private NBTTagCompound data;

    private final HashSet<EntityPlayerMP> watchingPlayers = new HashSet<>();

    private boolean populated = false;

    public long handle;

    public EBSGasTracker(World world, int ebsX, int ebsY, int ebsZ) {
        this.world = world;
        this.ebsX = ebsX;
        this.ebsY = ebsY;
        this.ebsZ = ebsZ;
    }

    public void setData(NBTTagCompound data) {
        this.data = data;
    }

    public void populate() {
        if (!world.getChunkProvider()
            .chunkExists(ebsX, ebsZ)) return;

        Chunk chunk = world.getChunkFromChunkCoords(ebsX, ebsZ);

        final int Y = this.ebsY * 16;

        HeightMap heightMap = (x, z) -> chunk.getPrecipitationHeight(x, z) - Y;

        populate(heightMap);

        if (data != null) {
            load(data);
            data = null;
        }
    }

    public void tick() {
        Chunk chunk = world.getChunkFromChunkCoords(ebsX, ebsZ);
        var updates = ((EBSExt) chunk.getBlockStorageArray()[ebsY]).pvnrt$getPendingNeighborUpdates();

        if (!populated) {
            populated = true;
            populate();
            // Full populate already captures current state; discard any pre-existing
            // notifications (e.g. from world generation) so they aren't re-processed.
            updates.clear();
        }

        GradientBuffer gradients;

        if (!watchingPlayers.isEmpty()) {
            gradients = new GradientBuffer();
        } else {
            gradients = null;
        }

        if (!updates.isEmpty()) {
            final int Y = this.ebsY * 16;

            HeightMap heightMap = (x, z) -> chunk.getPrecipitationHeight(x, z) - Y;

            VoxelPatchBuffer patches = new VoxelPatchBuffer();

            updates.forEach(coord -> {
                populate(
                    patches,
                    heightMap,
                    CoordinatePacker.unpackX(coord),
                    CoordinatePacker.unpackY(coord),
                    CoordinatePacker.unpackZ(coord),
                    true,
                    null);
            });

            updates.clear();

            GasManager.getGasManager(world).getSimulator().patchEBS(handle, patches, gradients, ebsX, ebsY, ebsZ);

            if (gradients != null) {
                for (var player : watchingPlayers) {
                    GradientTracker.UPDATE_GRADIENTS.sendToPlayer(player, new GradientUpdate(ebsX, ebsY, ebsZ, gradients));
                }
            }
        }

        for (Vector3ic tick : tickingBlocks) {
            final int x = ebsX * 16 + tick.x();
            final int y = ebsY * 16 + tick.y();
            final int z = ebsZ * 16 + tick.z();

            if (world.getBlock(x, y, z) instanceof GasAwareBlock gasAware) {
                gasAware.doGasTick(world, x, y, z, this, gradients);
            }
        }

        GasManager.getGasManager(world).getSimulator().tickEBS(handle, gradients);

        if (gradients != null) {
            for (var player : watchingPlayers) {
                GradientTracker.UPDATE_GRADIENTS.sendToPlayer(player, new GradientUpdate(ebsX, ebsY, ebsZ, gradients));
            }
        }
    }

    public void addPlayer(EntityPlayerMP player) {
        watchingPlayers.add(player);
    }

    public void removePlayer(EntityPlayerMP player) {
        watchingPlayers.remove(player);
    }

    public void populate(HeightMap heightMap) {
        this.tickingBlocks.clear();

        ByteArray3D occlusionCache = new ByteArray3D(28, 28, 28);

        final int eX = ebsX * 16;
        final int eY = ebsY * 16;
        final int eZ = ebsZ * 16;

        for (int y = -4; y < 24; y++) {
            for (int z = -4; z < 24; z++) {
                for (int x = -4; x < 24; x++) {
                    occlusionCache.set(x + 4, y + 4, z + 4, (byte) getOcclusionMask(world, eX + x, eY + y, eZ + z));
                }
            }
        }

        VoxelPatchBuffer patches = new VoxelPatchBuffer();

        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    populate(patches, heightMap, x, y, z, false, occlusionCache);
                }
            }
        }

        GasManager.getGasManager(world).getSimulator().patchEBS(handle, patches, null, ebsX, ebsY, ebsZ);
    }

    public void populate(int x, int y, int z) {
        Chunk chunk = world.getChunkFromChunkCoords(ebsX, ebsZ);

        final int Y = this.ebsY * 16;

        HeightMap heightMap = (x2, z2) -> chunk.getPrecipitationHeight(x2, z2) - Y;

        VoxelPatchBuffer patches = new VoxelPatchBuffer();

        populate(patches, heightMap, x, y, z, true, null);

        GasManager.getGasManager(world).getSimulator().patchEBS(handle, patches, null, ebsX, ebsY, ebsZ);
    }

    public void populate(VoxelPatchBuffer patches, HeightMap heightMap, int x, int y, int z, boolean incremental, @Nullable ByteArray3D occlusionCache) {
        if (incremental) {
            tickingBlocks.clear(x, y, z);
        }

        final int eX = ebsX * 16;
        final int eY = ebsY * 16;
        final int eZ = ebsZ * 16;

        if (world.getBlock(eX + x, eY + y, eZ + z) instanceof GasAwareBlock gasAware) {
            if (gasAware.processesGasTicks(world, eX + x, eY + y, eZ + z)) {
                tickingBlocks.set(x, y, z);
            }
        }

        // Calculate side presence mask
        int occlusion = occlusionCache != null ?
            occlusionCache.get(x + 4, y + 4, z + 4) :
            getOcclusionMask(world, eX + x, eY + y, eZ + z);

        if (occlusion == FULLY_OCCLUDED) {
            patches.addPatch(x, y, z, false, FULLY_OCCLUDED, 0);
            return;
        }

        boolean isAtmosphere = y > heightMap.getHeight(x, z) + RANGE && !isAdjacentToInteresting(x, y, z, occlusionCache);

        patches.addPatch(x, y, z, isAtmosphere, occlusion, getVolume(world, eX + x, eY + y, eZ + z));
    }

    private boolean isAdjacentToInteresting(int x, int y, int z, @Nullable ByteArray3D solidityCache) {
        final int eX = ebsX * 16;
        final int eY = ebsY * 16;
        final int eZ = ebsZ * 16;

        for (int dy = -RANGE; dy <= RANGE; dy++) {
            for (int dx = -RANGE; dx <= RANGE; dx++) {
                if (Math.abs(dx) + Math.abs(dy) > RANGE) continue;

                for (int dz = -RANGE; dz <= RANGE; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > RANGE) continue;

                    if (solidityCache != null) {
                        int x2 = dx + x;
                        int y2 = dy + y;
                        int z2 = dz + z;

                        if (solidityCache.get(x2 + 4, y2 + 4, z2 + 4) != 0) {
                            return true;
                        }
                    } else {
                        int x2 = dx + eX + x;
                        int y2 = dy + eY + y;
                        int z2 = dz + eZ + z;

                        if (getOcclusionMask(world, x2, y2, z2) != 0) {
                            return true;
                        }
                    }
                }
            }
        }

        return false;
    }

    public void load(NBTTagCompound data) {
        // TODO
    }

    private int getOcclusionMask(World world, int bx, int by, int bz) {
        Block block = world.getBlock(bx, by, bz);

        if (block instanceof GasAwareBlock gasAware) {
            return gasAware.getOcclusionMask(world, bx, by, bz);
        }

        if (block == Blocks.air) return 0;
        if (block.isOpaqueCube()) return FULLY_OCCLUDED;

        if (block instanceof IFluidBlock fluid) {
            float filled = Math.abs(fluid.getFilledPercentage(world, bx, by, bz));

            if (filled <= 0.00001) return FULLY_OCCLUDED;
            if (filled >= 0.9999) return 0;

            return ForgeDirection.DOWN.flag;
        }

        if (block instanceof BlockLiquid) {
            float filled = BlockLiquid.getLiquidHeightPercent(world.getBlockMetadata(bx, by, bz));

            if (filled <= 0.00001) return FULLY_OCCLUDED;
            if (filled >= 0.9999) return 0;

            return ForgeDirection.DOWN.flag;
        }

        int out = 0;

        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            if (block.isSideSolid(world, bx, by, bz, dir)) out |= dir.flag;
        }

        return out;
    }

    private float getVolume(World world, int bx, int by, int bz) {
        Block block = world.getBlock(bx, by, bz);

        if (block instanceof GasAwareBlock gasAware) {
            return gasAware.getVolume(world, bx, by, bz);
        }

        if (block == Blocks.air) return 1;
        if (block.isOpaqueCube()) return 0;

        if (block instanceof IFluidBlock fluid) {
            return Math.abs(fluid.getFilledPercentage(world, bx, by, bz));
        }

        if (block instanceof BlockLiquid) {
            return BlockLiquid.getLiquidHeightPercent(world.getBlockMetadata(bx, by, bz));
        }

        return 1;
    }

    @Override
    public EBSGasTracker clone() {
        try {
            EBSGasTracker clone = (EBSGasTracker) super.clone();

            clone.tickingBlocks = this.tickingBlocks.clone();

            return clone;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }
}
