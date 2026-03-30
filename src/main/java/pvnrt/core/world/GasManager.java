package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.hash.Fnv1a32;
import pvnrt.core.data.EBSGasTracker;
import pvnrt.gas.GasList;
import pvnrt.gas.IGasList;
import pvnrt.gas.MutableGasList;
import pvnrt.gas.WorldGasProvider;

public class GasManager {

    private static final int TICK_RATE = 20;

    public final World world;

    public GasManager(World world) {
        this.world = world;
    }

    public static GasManager getGasManager(World world) {
        return ((WorldExt) world).pvnrt$getGasManager();
    }

    public String getVoxelStatus(int x, int y, int z) {
        if (!world.getChunkProvider().chunkExists(x >> 4, z >> 4)) {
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

        return tracker.getStatus(x & 0xF, y & 0xF, z & 0xF);
    }

    public MutableGasList getVoxelGas(int x, int y, int z) {
        if (!world.getChunkProvider().chunkExists(x >> 4, z >> 4)) {
            return getAtmosphere();
        }

        Chunk chunk = world.getChunkFromBlockCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y >> 4];

        if (ebs == null) {
            return getAtmosphere();
        }

        EBSGasTracker tracker = ((EBSExt) ebs).pvnrt$getGasTracker();

        if (tracker == null) {
            return getAtmosphere();
        }

        return tracker.getContents(x & 0xF, y & 0xF, z & 0xF);
    }

    public float getVoxelVolume(int x, int y, int z) {
        if (!world.getChunkProvider().chunkExists(x >> 4, z >> 4)) {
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

        return tracker.getVolume(x & 0xF, y & 0xF, z & 0xF);
    }

    public String populate(int x, int y, int z) {
        if (!world.getChunkProvider().chunkExists(x >> 4, z >> 4)) {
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

        tracker.populate();

        return "populated";
    }

    public void eject(int x, int y, int z, GasList gas) {
        EBSGasTracker tracker = getTracker(x >> 4, y >> 4, z >> 4);

        if (tracker == null) return;

        tracker.addGas(x & 0xF, y & 0xF, z & 0xF, gas);
    }

    public @Nullable EBSGasTracker getTracker(int x, int y, int z) {
        if (!world.getChunkProvider().chunkExists(x, z)) {
            return null;
        }

        Chunk chunk = world.getChunkFromChunkCoords(x, z);

        ExtendedBlockStorage ebs = chunk.getBlockStorageArray()[y];

        if (ebs == null) {
            return null;
        }

        return ((EBSExt) ebs).pvnrt$getGasTracker();
    }

    public MutableGasList getAtmosphere() {
        return world.provider instanceof WorldGasProvider provider ? provider.getAtmosphericGasses() : IGasList.EMPTY;
    }

    private int tickCounter;

    public void tick() {
        ChunkProviderServer server = (ChunkProviderServer) world.getChunkProvider();

        outer: for (Chunk chunk : server.loadedChunks) {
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
        return world.getChunkProvider().chunkExists(chunk.xPosition + dx, chunk.zPosition + dz);
    }
}
