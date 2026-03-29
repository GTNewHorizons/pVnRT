package pvnrt.core.data;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidBlock;

import org.joml.Vector3ic;

import gnu.trove.procedure.TIntObjectProcedure;
import pvnrt.core.world.GasManager;
import pvnrt.gas.GasList;
import pvnrt.gas.IGasList;
import pvnrt.gas.MutableGasList;
import pvnrt.gas.WorldGasProvider;
import pvnrt.gradient.GradientBuffer;
import pvnrt.gradient.GradientTracker;
import pvnrt.gradient.GradientUpdate;

public class EBSGasTracker implements Cloneable {

    private static final int RANGE = 4;
    public static final int FULLY_OCCLUDED = 0b111111;

    private final World world;
    private final int ebsX, ebsY, ebsZ;

    private VoxelTracker voxels = new VoxelTracker(16 * 16 * 16);
    private GasBuffer gasses = new GasBuffer();
    /// Voxels that are actively being simulated.
    private BooleanArray3D activeVoxels = new BooleanArray3D(16, 16, 16);

    private NBTTagCompound data;

    private final HashSet<EntityPlayerMP> watchingPlayers = new HashSet<>();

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

    private boolean populated = false;

    public void tick() {
        if (!populated) {
            populated = true;
            populate();
        }

        GradientBuffer gradients = null;

        if (!watchingPlayers.isEmpty()) {
            gradients = new GradientBuffer();
        }

        for (Vector3ic pos : activeVoxels) {
            int x = pos.x();
            int y = pos.y();
            int z = pos.z();

            try (VoxelView primary = this.voxels.get(index(x, y, z))) {
                float gx = 0, gy = 0, gz = 0;

                MutableGasList primaryGas = getGasInfo(primary);

                if (primaryGas == null) continue;

                int mask = primary.getOcclusionMask();

                dirs: for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
                    if ((mask & dir.flag) != 0) continue;

                    // We don't want to check half of the adjacent voxels because they'll likely call .mix on the
                    // current voxel.
                    // The only case where we want to call .mix on these voxels is if they're WORLD_ATMOSPHERE voxels,
                    // because those voxels don't tick.
                    boolean skippable = switch (dir) {
                        case DOWN, SOUTH, WEST -> true;
                        case UP, NORTH, EAST, UNKNOWN -> false;
                    };

                    int x2 = x + dir.offsetX;
                    int y2 = y + dir.offsetY;
                    int z2 = z + dir.offsetZ;

                    if (x2 >= 0 && x2 < 16 && y2 >= 0 && y2 < 16 && z2 >= 0 && z2 < 16) {
                        try (VoxelView secondary = this.voxels.get(index(x2, y2, z2))) {
                            VoxelStatus status = secondary.getStatus();
                            if (status == VoxelStatus.OCCLUDED) continue dirs;
                            if (skippable && status != VoxelStatus.WORLD_ATMOSPHERE) continue dirs;
                            if ((secondary.getOcclusionMask() & dir.getOpposite().flag) != 0) continue dirs;

                            MutableGasList secondaryGas = getGasInfo(secondary);

                            if (secondaryGas != null) {
                                float mag = primaryGas.mix(secondaryGas, primary.getVolume(), secondary.getVolume());

                                gx += mag * dir.offsetX;
                                gy += mag * dir.offsetY;
                                gz += mag * dir.offsetZ;
                            }
                        }
                    } else {
                        int eX = this.ebsX + (x2 >> 4);
                        int eY = this.ebsY + (y2 >> 4);
                        int eZ = this.ebsZ + (z2 >> 4);

                        EBSGasTracker adjTracker = GasManager.getGasManager(world).getTracker(eX, eY, eZ);

                        if (adjTracker != null) {
                            try (VoxelView secondary = adjTracker.voxels.get(index(x2 & 0xF, y2 & 0xF, z2 & 0xF))) {
                                VoxelStatus status = secondary.getStatus();
                                if (status == VoxelStatus.OCCLUDED) continue dirs;
                                if (skippable && status != VoxelStatus.WORLD_ATMOSPHERE) continue dirs;
                                if ((secondary.getOcclusionMask() & dir.getOpposite().flag) != 0) continue dirs;

                                MutableGasList secondaryGas = adjTracker.getGasInfo(secondary);

                                if (secondaryGas != null) {
                                    float mag = primaryGas.mix(secondaryGas, primary.getVolume(), secondary.getVolume());

                                    gx += mag * dir.offsetX;
                                    gy += mag * dir.offsetY;
                                    gz += mag * dir.offsetZ;
                                }
                            }
                        }
                    }
                }

                if (gradients != null) {
                    if (Math.abs(gx) > 1 || Math.abs(gy) > 1 || Math.abs(gz) > 1) {
                        gradients.addGradient(x, y, z, gx, gy, gz);
                    }
                }
            }
        }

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

    private MutableGasList getGasInfo(VoxelView voxel) {
        switch (voxel.getStatus()) {
            case OCCLUDED -> {
                return null;
            }
            case ACTIVE -> {
                return this.gasses.voxelGasses.get(voxel.getGasPointer());
            }
            case WORLD_ATMOSPHERE -> {
                return getAtmosphere();
            }
            default -> throw new IllegalStateException("Unexpected value: " + voxel.getStatus());
        }
    }

    public String getStatus(int x, int y, int z) {
        try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
            return voxel.toString();
        }
    }

    public IGasList getContents(int x, int y, int z) {
        try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
            VoxelStatus status = voxel.getStatus();

            if (status == VoxelStatus.OCCLUDED) return IGasList.EMPTY;
            if (status == VoxelStatus.WORLD_ATMOSPHERE) return getAtmosphere();
            if (!voxel.hasGasPointer()) return getAtmosphere();

            return gasses.voxelGasses.get(voxel.getGasPointer());
        }
    }

    public void addGas(int x, int y, int z, GasList gas) {
        try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
            MutableGasList voxelGas = getGasInfo(voxel);

            if (voxelGas == null) return;

            gas.ejectAll(voxelGas);
        }
    }

    /// Scans the EBS to determine which voxels need gas simulation, and allocates a [GasInfo] object for those voxels.
    public void populate(HeightMap heightMap) {
        this.activeVoxels.clear();

        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    populate(heightMap, x, y, z, false);
                }
            }
        }
    }

    public void populate(HeightMap heightMap, int x, int y, int z, boolean incremental) {
        if (incremental) {
            activeVoxels.clear(x, y, z);
        }

        GasInfo existingGas = null;

        try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
            if (voxel.hasGasPointer()) {
                existingGas = this.gasses.voxelGasses.remove(voxel.getGasPointer());
                voxel.clearGasPointer();
            }

            voxel.setStatus(VoxelStatus.OCCLUDED);
            voxel.setOcclusionMask(FULLY_OCCLUDED);
            voxel.setVolume(0);
        }

        final int eX = ebsX * 16;
        final int eY = ebsY * 16;
        final int eZ = ebsZ * 16;

        // Calculate side presence mask
        int solidity = getSolidity(world, eX + x, eY + y, eZ + z);

        // All sides solid, no point in checking further since voxels are fully occluded by default
        if (solidity == FULLY_OCCLUDED) {
            if (existingGas != null) {
                pushGasOut(x, y, z, existingGas);
            }

            return;
        }

        boolean adjacentToInteresting = false;

        for (int dy = -RANGE; dy <= RANGE; dy++) {
            for (int dx = -RANGE; dx <= RANGE; dx++) {
                if (Math.abs(dx) + Math.abs(dy) > RANGE) continue;

                for (int dz = -RANGE; dz <= RANGE; dz++) {
                    if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > RANGE) continue;

                    int x2 = dx + eX + x;
                    int y2 = dy + eY + y;
                    int z2 = dz + eZ + z;

                    if (getSolidity(world, x2, y2, z2) != 0) {
                        adjacentToInteresting = true;
                        break;
                    }
                }
            }
        }

        if (!adjacentToInteresting && heightMap.getHeight(x, z) < y) {
            try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
                voxel.setOcclusionMask(0);
                voxel.setVolume(getVolume(world, eX + x, eY + y, eZ + z));
                voxel.setStatus(VoxelStatus.WORLD_ATMOSPHERE);

                if (existingGas != null) {
                    // TODO: add to chunk gas list
                }
            }
        } else {
            try (VoxelView voxel = this.voxels.get(index(x, y, z))) {
                voxel.setStatus(VoxelStatus.ACTIVE);
                voxel.setOcclusionMask(solidity);
                voxel.setVolume(getVolume(world, eX + x, eY + y, eZ + z));

                if (existingGas == null) {
                    existingGas = new GasInfo();
                }

                voxel.setGasPointer(this.gasses.voxelGasses.insert(existingGas));
                this.activeVoxels.set(x, y, z);
            }
        }
    }

    private void pushGasOut(int x, int y, int z, GasInfo gas) {
        // TODO
    }

    public void load(NBTTagCompound data) {
        // TODO
    }

    public MutableGasList getAtmosphere() {
        return world.provider instanceof WorldGasProvider provider ? provider.getAtmosphericGasses() : IGasList.EMPTY;
    }

    private int getSolidity(World world, int bx, int by, int bz) {
        Block block = world.getBlock(bx, by, bz);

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

    private int getVolume(World world, int bx, int by, int bz) {
        Block block = world.getBlock(bx, by, bz);

        if (block == Blocks.air) return 15;
        if (block.isOpaqueCube()) return 0;

        if (block instanceof IFluidBlock fluid) {
            float filled = Math.abs(fluid.getFilledPercentage(world, bx, by, bz));

            return (int) (15 * filled);
        }

        if (block instanceof BlockLiquid) {
            float filled = BlockLiquid.getLiquidHeightPercent(world.getBlockMetadata(bx, by, bz));

            return (int) (15 * filled);
        }

        return 15;
    }

    private static int index(int x, int y, int z) {
        return (y * 16 + z) * 16 + x;
    }

    @Override
    public EBSGasTracker clone() {
        try {
            EBSGasTracker clone = (EBSGasTracker) super.clone();

            clone.voxels = this.voxels.clone();
            clone.gasses = this.gasses.clone();
            clone.activeVoxels = this.activeVoxels.clone();

            return clone;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }

    public enum VoxelStatus {
        /// Block is fully occupied and no simulation should take place since the voxel cannot store a gas
        OCCLUDED,
        /// Block can contain gas and the full simulation should take place.
        ACTIVE,
        /// Block is on the surface and far enough from an occupied block that simulating it is pointless. Its
        /// atmosphere and pressure gradient (wind) is determined by the world.
        WORLD_ATMOSPHERE;
    }

    private static class VoxelView implements AutoCloseable {

        private static final int GAS_PTR_MASK = 0b1111_1111_1111;
        private static final int GAS_PTR_PRESENCE = 0b1 << 14;
        public static final int OCCLUSION_MASK = FULLY_OCCLUDED;
        public static final int VOLUME_MASK = 0b1111;

        private final ArrayDeque<VoxelView> pool;
        private final int[] data;
        private int index;

        /*
        Memory layout:
        - Bits 26-31: unused
        - Bits 20-25: occlusion
        - Bits 15-19: voxel volume (quantized to 0-15)
        - Bit 14: true when the gas buffer pointer is present
        - Bits 12 & 13: voxel status
        - Bits 0-11: pointer/index into gas buffer. Undefined if voxel is occluded or world atmosphere.
         */

        public VoxelView(ArrayDeque<VoxelView> pool, int[] data) {
            this.pool = pool;
            this.data = data;
        }

        @Override
        public void close() {
            this.index = -1;
            if (pool != null) pool.add(this);
        }

        public VoxelStatus getStatus() {
            int value = data[index];

            int status = value >> 12 & 0b0011;

            return switch (status) {
                case 0 -> VoxelStatus.OCCLUDED;
                case 1 -> VoxelStatus.ACTIVE;
                case 2 -> VoxelStatus.WORLD_ATMOSPHERE;
                default -> throw new AssertionError();
            };
        }

        public void setStatus(VoxelStatus status) {
            data[index] = data[index] & ~(0b11 << 12) | status.ordinal() << 12;
        }

        public boolean hasGasPointer() {
            return (data[index] & GAS_PTR_PRESENCE) != 0;
        }

        public int getGasPointer() {
            int value = data[index];

            return value & GAS_PTR_MASK;
        }

        public void setGasPointer(int pointer) {
            data[index] = data[index] & ~GAS_PTR_MASK | GAS_PTR_PRESENCE | pointer;
        }

        public void clearGasPointer() {
            data[index] = data[index] & ~GAS_PTR_MASK & ~GAS_PTR_PRESENCE;
        }

        public int getOcclusionMask() {
            int value = data[index];

            int status = value >> 12 & 0b0011;

            // Block is occluded, no sides can transfer gas
            if (status == 0) return OCCLUSION_MASK;

            return (value >> 20) & OCCLUSION_MASK;
        }

        public void setOcclusionMask(int mask) {
            data[index] = data[index] & ~(OCCLUSION_MASK << 20) | ((mask & OCCLUSION_MASK) << 20);
        }

        public int getVolume() {
            int value = data[index];

            return value >> 15 & VOLUME_MASK;
        }

        public void setVolume(int volume) {
            data[index] = data[index] & ~(VOLUME_MASK << 15) | ((volume & VOLUME_MASK) << 15);
        }

        @Override
        public String toString() {
            return String.format(
                "VoxelView{status=%s, has gas=%s, gas pointer=%s, occlusion=%s, volume=%d}",
                getStatus(),
                hasGasPointer(),
                getGasPointer(),
                Integer.toBinaryString(getOcclusionMask()),
                getVolume());
        }
    }

    private static class VoxelTracker implements PrimitiveBuffer<VoxelView>, Cloneable {

        private final ArrayDeque<VoxelView> pool = new ArrayDeque<>(4);
        private final int[] data;

        public VoxelTracker(int size) {
            data = new int[size];
        }

        @Override
        public void clear() {
            Arrays.fill(data, 0);
        }

        @Override
        public int size() {
            return data.length;
        }

        @Override
        public VoxelView get(int index) {
            VoxelView view;

            if (pool.isEmpty()) {
                view = new VoxelView(pool, data);
            } else {
                view = pool.pop();
            }

            view.index = index;

            return view;
        }

        @Override
        public void forEachSlow(TIntObjectProcedure<VoxelView> fn) {
            for (int i = 0; i < data.length; i++) {
                VoxelView handle = new VoxelView(null, this.data);

                handle.index = i;

                if (!fn.execute(i, handle)) break;
            }
        }

        @Override
        public void forEachFast(TIntObjectProcedure<VoxelView> fn) {
            VoxelView handle = new VoxelView(null, this.data);

            for (int i = 0; i < data.length; i++) {
                handle.index = i;

                if (!fn.execute(i, handle)) break;
            }
        }

        @Override
        public Iterator<VoxelView> iteratorSlow() {
            return new Iterator<>() {

                private int i;

                @Override
                public boolean hasNext() {
                    return i < data.length;
                }

                @Override
                public VoxelView next() {
                    VoxelView handle = new VoxelView(null, data);
                    handle.index = i++;
                    return handle;
                }
            };
        }

        @Override
        public Iterator<VoxelView> iteratorFast() {
            return new Iterator<>() {

                private int i;
                private final VoxelView handle = new VoxelView(null, data);

                @Override
                public boolean hasNext() {
                    return i < data.length;
                }

                @Override
                public VoxelView next() {
                    handle.index = i++;
                    return handle;
                }
            };
        }

        @Override
        public VoxelTracker clone() {
            VoxelTracker clone = new VoxelTracker(this.data.length);
            System.arraycopy(this.data, 0, clone.data, 0, this.data.length);
            return clone;
        }
    }

    public static class GasInfo extends GasList {

        public GasInfo() {
        }

        public GasInfo(IGasList other) {
            super(other);
        }

        @Override
        public GasInfo clone() {
            return (GasInfo) super.clone();
        }
    }

    private static class GasBuffer implements Cloneable {

        /// Use a [SimpleSparseSet] so that we can truncate the indices to 12 bits (0-4095).
        public SimpleSparseSet<GasInfo> voxelGasses = new SimpleSparseSet<>();

        @Override
        public GasBuffer clone() {
            try {
                GasBuffer clone = (GasBuffer) super.clone();

                clone.voxelGasses = this.voxelGasses.clone(GasInfo::clone);

                return clone;
            } catch (CloneNotSupportedException e) {
                throw new AssertionError();
            }
        }
    }
}
