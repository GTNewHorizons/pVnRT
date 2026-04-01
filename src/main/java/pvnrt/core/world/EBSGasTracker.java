package pvnrt.core.world;

import java.nio.ByteBuffer;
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

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3ic;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import gnu.trove.procedure.TIntObjectProcedure;
import pvnrt.block.GasAwareBlock;
import pvnrt.core.data.BooleanArray3D;
import pvnrt.core.data.ByteArray3D;
import pvnrt.core.data.PrimitiveBuffer;
import pvnrt.core.data.SimpleSparseSet;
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
    /// Blocks that want to have [GasAwareBlock#doGasTick(EBSGasTracker, int, int, int, GradientBuffer)] called.
    private BooleanArray3D tickingBlocks = new BooleanArray3D(16, 16, 16);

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

        GradientBuffer gradients;

        if (!watchingPlayers.isEmpty()) {
            gradients = new GradientBuffer();
        } else {
            gradients = null;
        }

        Chunk chunk = world.getChunkFromChunkCoords(ebsX, ebsZ);

        var updates = ((EBSExt) chunk.getBlockStorageArray()[ebsY]).pvnrt$getPendingNeighborUpdates();

        if (!updates.isEmpty()) {
            final int Y = this.ebsY * 16;

            HeightMap heightMap = (x, z) -> chunk.getPrecipitationHeight(x, z) - Y;

            updates.forEach(coord -> {
                populate(
                    heightMap,
                    CoordinatePacker.unpackX(coord),
                    CoordinatePacker.unpackY(coord),
                    CoordinatePacker.unpackZ(coord),
                    true,
                    gradients,
                    null);
            });

            updates.clear();
        }

        for (Vector3ic tick : tickingBlocks) {
            final int x = ebsX * 16 + tick.x();
            final int y = ebsY * 16 + tick.y();
            final int z = ebsZ * 16 + tick.z();

            if (world.getBlock(x, y, z) instanceof GasAwareBlock gasAware) {
                gasAware.doGasTick(world, x, y, z, this, gradients);
            }
        }

        for (Vector3ic pos : activeVoxels) {
            int x = pos.x();
            int y = pos.y();
            int z = pos.z();

            try (VoxelView primary = this.getVoxel(x, y, z)) {
                float gx = 0, gy = 0, gz = 0;

                MutableGasList primaryGas = getGasInfo(primary);

                if (primaryGas == null) continue;

                int mask = primary.getOcclusionMask();

                for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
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

                    EBSGasTracker tracker;

                    if (x2 >= 0 && x2 < 16 && y2 >= 0 && y2 < 16 && z2 >= 0 && z2 < 16) {
                        tracker = this;
                    } else {
                        int eX = this.ebsX + (x2 >> 4);
                        int eY = this.ebsY + (y2 >> 4);
                        int eZ = this.ebsZ + (z2 >> 4);

                        tracker = GasManager.getGasManager(world)
                            .getTracker(eX, eY, eZ);
                    }

                    if (tracker != null) {
                        try (VoxelView secondary = tracker.getVoxel(x2 & 0xF, y2 & 0xF, z2 & 0xF)) {
                            VoxelStatus status = secondary.getStatus();
                            if (status == VoxelStatus.OCCLUDED) continue;
                            if (skippable && status != VoxelStatus.WORLD_ATMOSPHERE) continue;
                            if ((secondary.getOcclusionMask() & dir.getOpposite().flag) != 0) continue;

                            MutableGasList secondaryGas = tracker.getGasInfo(secondary);

                            if (secondaryGas != null) {
                                float mag = primaryGas.mix(secondaryGas, primary.getVolume(), secondary.getVolume(), 0f);

                                gx += mag * dir.offsetX;
                                gy += mag * dir.offsetY;
                                gz += mag * dir.offsetZ;
                            }
                        }
                    }
                }

                if (gradients != null) {
                    double gmag2 = gx * gx + gy * gy + gz * gz;

                    if (gmag2 > 0.1) {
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
        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            return voxel.toString();
        }
    }

    public MutableGasList getContents(int x, int y, int z) {
        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            VoxelStatus status = voxel.getStatus();

            if (status == VoxelStatus.OCCLUDED) return IGasList.EMPTY;
            if (status == VoxelStatus.WORLD_ATMOSPHERE) return getAtmosphere();
            if (!voxel.hasGasPointer()) return getAtmosphere();

            return gasses.voxelGasses.get(voxel.getGasPointer());
        }
    }

    public float getVolume(int x, int y, int z) {
        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            VoxelStatus status = voxel.getStatus();

            if (status == VoxelStatus.OCCLUDED) return 0;
            if (status == VoxelStatus.WORLD_ATMOSPHERE) return 1;

            return voxel.getVolume();
        }
    }

    public void addGas(int x, int y, int z, GasList gas) {
        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            MutableGasList voxelGas = getGasInfo(voxel);

            if (voxelGas == null) return;

            gas.ejectAll(voxelGas);
        }
    }

    /// Scans the EBS to determine which voxels need gas simulation, and allocates a [GasInfo] object for those voxels.
    public void populate(HeightMap heightMap) {
        this.activeVoxels.clear();

        ByteArray3D cache = new ByteArray3D(28, 28, 28);

        final int eX = ebsX * 16;
        final int eY = ebsY * 16;
        final int eZ = ebsZ * 16;

        for (int y = -4; y < 24; y++) {
            for (int z = -4; z < 24; z++) {
                for (int x = -4; x < 24; x++) {
                    cache.set(x + 4, y + 4, z + 4, (byte) getOcclusionMask(world, eX + x, eY + y, eZ + z));
                }
            }
        }

        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    populate(heightMap, x, y, z, false, null, cache);
                }
            }
        }
    }

    public void populate(HeightMap heightMap, int x, int y, int z, boolean incremental, @Nullable GradientBuffer gradients, @Nullable ByteArray3D occlusionCache) {
        if (incremental) {
            activeVoxels.clear(x, y, z);
            tickingBlocks.clear(x, y, z);
        }

        GasInfo existingGas = null;

        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            if (voxel.hasGasPointer()) {
                existingGas = this.gasses.voxelGasses.remove(voxel.getGasPointer());
                voxel.clearGasPointer();
            }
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

        // All sides solid, no point in checking further since voxels are fully occluded by default
        if (occlusion == FULLY_OCCLUDED) {
            if (existingGas != null) {
                pushGasOut(x, y, z, existingGas, gradients);
            }

            try (VoxelView voxel = this.getVoxel(x, y, z)) {
                voxel.setStatus(VoxelStatus.OCCLUDED);
                voxel.setOcclusionMask(FULLY_OCCLUDED);
                voxel.setVolume(0);
            }

            return;
        }

        try (VoxelView voxel = this.getVoxel(x, y, z)) {
            voxel.setStatus(VoxelStatus.OCCLUDED);
            voxel.setOcclusionMask(FULLY_OCCLUDED);
            voxel.setVolume(0);
        }

        if (heightMap.getHeight(x, z) < y - RANGE && !isAdjacentToInteresting(x, y, z, occlusionCache)) {
            try (VoxelView voxel = this.getVoxel(x, y, z)) {
                voxel.setOcclusionMask(0);
                voxel.setVolume(getVolume(world, eX + x, eY + y, eZ + z));
                voxel.setStatus(VoxelStatus.WORLD_ATMOSPHERE);

                if (existingGas != null) {
                    // TODO: add to chunk gas list
                }
            }
        } else {
            try (VoxelView voxel = this.getVoxel(x, y, z)) {
                voxel.setStatus(VoxelStatus.ACTIVE);
                voxel.setOcclusionMask(occlusion);
                voxel.setVolume(getVolume(world, eX + x, eY + y, eZ + z));

                if (existingGas == null) {
                    existingGas = new GasInfo();
                }

                voxel.setGasPointer(this.gasses.voxelGasses.insert(existingGas));
                this.activeVoxels.set(x, y, z);
            }
        }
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

    private void pushGasOut(int x, int y, int z, GasInfo gas, @Nullable GradientBuffer gradients) {
        try (VoxelView primary = this.getVoxel(x, y, z)) {
            int mask = primary.getOcclusionMask();

            int presence = 0;

            for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
                if ((mask & dir.flag) != 0) continue;

                int x2 = x + dir.offsetX;
                int y2 = y + dir.offsetY;
                int z2 = z + dir.offsetZ;

                EBSGasTracker tracker = getRelativeTracker(x2, y2, z2);

                if (tracker == null) continue;

                try (VoxelView secondary = tracker.getVoxel(x2 & 0xF, y2 & 0xF, z2 & 0xF)) {
                    if (secondary.getStatus() == VoxelStatus.OCCLUDED) continue;
                    if ((secondary.getOcclusionMask() & dir.getOpposite().flag) != 0) continue;

                    if (tracker.getGasInfo(secondary) == null) continue;

                    presence |= dir.flag;
                }
            }

            if (presence == 0) return;

            float totalAmountFraction = gas.totalAmount() / Integer.bitCount(presence);

            for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
                if ((presence & dir.flag) == 0) continue;

                int x2 = x + dir.offsetX;
                int y2 = y + dir.offsetY;
                int z2 = z + dir.offsetZ;

                EBSGasTracker tracker = getRelativeTracker(x2, y2, z2);

                if (tracker == null) continue;

                try (VoxelView secondary = tracker.getVoxel(x2 & 0xF, y2 & 0xF, z2 & 0xF)) {
                    int remaining = Integer.bitCount(presence);

                    MutableGasList secondaryGas = tracker.getGasInfo(secondary);

                    if (remaining == 0) break;

                    if (remaining == 1) {
                        gas.ejectAll(secondaryGas);
                    } else {
                        gas.ejectRatio(secondaryGas, 1f / remaining);
                    }

                    presence &= ~dir.flag;

                    if (gradients != null) {
                        gradients.addGradient(
                            x + dir.offsetX,
                            y + dir.offsetY,
                            z + dir.offsetZ,
                            dir.offsetX * totalAmountFraction,
                            dir.offsetY * totalAmountFraction,
                            dir.offsetZ * totalAmountFraction);
                    }
                }
            }
        }
    }

    public final VoxelView getVoxel(int x, int y, int z) {
        return voxels.get(index(x, y, z));
    }

    private @Nullable EBSGasTracker getRelativeTracker(int relX, int relY, int relZ) {
        if (relX >= 0 && relX < 16 && relY >= 0 && relY < 16 && relZ >= 0 && relZ < 16) {
            return this;
        } else {
            int eX = this.ebsX + (relX >> 4);
            int eY = this.ebsY + (relY >> 4);
            int eZ = this.ebsZ + (relZ >> 4);

            return GasManager.getGasManager(world)
                .getTracker(eX, eY, eZ);
        }
    }

    public void load(NBTTagCompound data) {
        // TODO
    }

    public MutableGasList getAtmosphere() {
        return world.provider instanceof WorldGasProvider provider ? provider.getAtmosphericGasses() : IGasList.EMPTY;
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

    public static class VoxelView implements AutoCloseable {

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

        private static float map(float x, float in_min, float in_max, float out_min, float out_max) {
            return (x - in_min) * (out_max - out_min) / (in_max - in_min) + out_min;
        }

        private static int clamp(int x, int min, int max) {
            return Math.max(min, Math.min(max, x));
        }

        public float getVolume() {
            int value = data[index];

            int volume = value >> 15 & VOLUME_MASK;

            return map(volume, 0, 15, 0, 1);
        }

        public void setVolume(float volume) {
            int quantized = (int) map(volume, 0, 1, 0, 15);

            data[index] = data[index] & ~(VOLUME_MASK << 15) | ((clamp(quantized, 0, 15) & VOLUME_MASK) << 15);
        }

        @Override
        public String toString() {
            return String.format(
                "VoxelView{status=%s, has gas=%s, gas pointer=%s, occlusion=%s, volume=%.2fm^3}",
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
        public ByteBuffer toDirectBuffer() {
            return null;
        }

        @Override
        public void fromBuffer(ByteBuffer buffer) {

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
