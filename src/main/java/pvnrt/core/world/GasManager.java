package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.hash.Fnv1a32;
import pvnrt.gas.FixedGasList;
import pvnrt.gas.GasList;
import pvnrt.gas.IGasList;
import pvnrt.gas.MutableGasList;
import pvnrt.gas.WorldGasProvider;
import pvnrt.rust.NativeGasSimulator;

public class GasManager implements AutoCloseable {

    private static final int TICK_RATE = 20;

    public final World world;

    public final NativeGasSimulator simulator;

    public GasManager(World world) {
        this.world = world;
        simulator = new NativeGasSimulator(world.provider instanceof WorldGasProvider provider
            ? provider.getAtmosphericGasses()
            : new FixedGasList(new GasList()));
    }

    public static GasManager getGasManager(World world) {
        return ((WorldExt) world).pvnrt$getGasManager();
    }

    public NativeGasSimulator getSimulator() {
        return simulator;
    }

    @Override
    public void close() {
        simulator.close();
    }

    public String getVoxelStatus(int x, int y, int z) {
        if (!world.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) {
            return "missing chunk";
        }

        Chunk chunk = world.getChunkFromBlockCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y >> 4];

        if (ebs == null) {
            return "missing ebs";
        }

        EBSGasTracker tracker = ((EBSExt) ebs).pvnrt$getGasTracker();

        if (tracker == null) {
            return "missing tracker";
        }

        return getSimulator().getVoxelStatus(x, y, z);
    }

    public IGasList getVoxelGas(int x, int y, int z) {
        if (!world.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) {
            return getAtmosphere();
        }

        return getSimulator().getVoxelContents(x, y, z);
    }

    public float getVoxelVolume(int x, int y, int z) {
        if (!world.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) {
            return 1;
        }

        Chunk chunk = world.getChunkFromBlockCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y >> 4];

        if (ebs == null) {
            return 1;
        }

        EBSGasTracker tracker = ((EBSExt) ebs).pvnrt$getGasTracker();

        if (tracker == null) {
            return 1;
        }

        return getSimulator().getVoxelInfo(x, y, z).getRealVolume();
    }

    public String populate(int x, int y, int z) {
        if (!world.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) {
            return "missing chunk";
        }

        Chunk chunk = world.getChunkFromBlockCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y >> 4];

        if (ebs == null) {
            return "missing ebs";
        }

        EBSGasTracker tracker = ((EBSExt) ebs).pvnrt$getGasTracker();

        if (tracker == null) {
            return "missing tracker";
        }

        tracker.populate(x & 0xF, y & 0xF, z & 0xF);

        return "populated";
    }

    public void addGas(int x, int y, int z, IGasList gas) {
        getSimulator().addGas(x, y, z, gas);
    }

    public @Nullable EBSGasTracker getTracker(int x, int y, int z) {
        if (!world.getChunkProvider()
            .chunkExists(x, z)) {
            return null;
        }

        Chunk chunk = world.getChunkFromChunkCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y];

        if (ebs == null) {
            return null;
        }

        return ((EBSExt) ebs).pvnrt$getGasTracker();
    }

    /// Mixes the gasses in two voxels.
    /// @param pressureBias The bias to apply on the 1 -> 2 pressure differential (useful for things like fans)
    /// @param checkValve When true, gas will not flow backwards into voxel 1 from voxel 2 if its volume is too low.
    /// @return The number of mols transferred.
    public float mixGasses(int x1, int y1, int z1, int x2, int y2, int z2, float pressureBias, boolean checkValve) {
        return getSimulator().mixGasses(x1, y1, z1, x2, y2, z2, pressureBias, checkValve);
    }

    public MutableGasList getAtmosphere() {
        return world.provider instanceof WorldGasProvider provider ? provider.getAtmosphericGasses() : IGasList.EMPTY;
    }

    private int tickCounter;

    public void tick() {
        ChunkProviderServer server = (ChunkProviderServer) world.getChunkProvider();

        outer:
        for (Chunk chunk : server.loadedChunks) {
            int hash = Fnv1a32.initialState();
            hash = Fnv1a32.hashStep(hash, chunk.xPosition);
            hash = Fnv1a32.hashStep(hash, chunk.zPosition);

            if ((hash + tickCounter) % TICK_RATE != 0) continue;

            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;

                    // Prevent chunk loading cascades
                    if (!isPresent(chunk, dx, dz)) continue outer;
                }
            }

            for (ExtendedBlockStorage ebs : chunk.getBlockStorageArray()) {
                if (ebs == null) continue;

                var tracker = ((EBSExt) ebs).pvnrt$getGasTracker();

                if (tracker == null) {
                    tracker = new EBSGasTracker(world, chunk.xPosition, ebs.getYLocation() >> 4, chunk.zPosition);
                    ((EBSExt) ebs).pvnrt$setGasTracker(tracker);
                    tracker.handle = getSimulator().addEBS(chunk.xPosition, ebs.getYLocation() >> 4, chunk.zPosition);
                }

                tracker.tick();

                NBTTagCompound data = ((EBSExt) ebs).pvnrt$getTrackerData();

                if (data != null) {
                    ((EBSExt) ebs).pvnrt$setTrackerData(null);
                    tracker.load(data);
                }
            }
        }

        tickCounter++;
    }

    private boolean isPresent(Chunk chunk, int dx, int dz) {
        return world.getChunkProvider()
            .chunkExists(chunk.xPosition + dx, chunk.zPosition + dz);
    }
}
