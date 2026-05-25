package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.util.Constants.NBT;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.falsepattern.chunk.api.DataManager;
import com.falsepattern.chunk.api.DataManager.SubChunkDataManager;
import pvnrt.PVNRT;

public class GasDataManager implements DataManager, SubChunkDataManager {

    @Override
    public String domain() {
        return PVNRT.MODID;
    }

    @Override
    public String id() {
        return "gas";
    }

    @Override
    public void writeSubChunkToNBT(Chunk chunk, ExtendedBlockStorage subChunk, NBTTagCompound nbt) {
        EBSGasTracker tracker = ((EBSExt) subChunk).pvnrt$getGasTracker();
        if (tracker == null) return;

        byte[] data = tracker.save();
        nbt.setByteArray("gasData", data);
    }

    @Override
    public void readSubChunkFromNBT(Chunk chunk, ExtendedBlockStorage subChunk, NBTTagCompound nbt) {
        if (nbt.hasKey("gasData", NBT.TAG_BYTE_ARRAY)) {
            ((EBSExt) subChunk).pvnrt$setTrackerData(nbt.getByteArray("gasData"));
        }
    }

    @Override
    public void cloneSubChunk(Chunk fromChunk, ExtendedBlockStorage from, ExtendedBlockStorage to) {
        EBSGasTracker tracker = ((EBSExt) from).pvnrt$getGasTracker();

        ((EBSExt) to).pvnrt$setGasTracker(tracker == null ? null : tracker.clone());
    }

    @Override
    public @NotNull String version() {
        return "1";
    }

    @Override
    public @Nullable String newInstallDescription() {
        return null;
    }

    @Override
    public @NotNull String uninstallMessage() {
        return "Gasses will be lost.";
    }

    @Override
    public @Nullable String versionChangeMessage(String priorVersion) {
        return null;
    }
}
