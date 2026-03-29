package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.falsepattern.chunk.api.DataManager;
import com.falsepattern.chunk.api.DataManager.SubChunkDataManager;
import pvnrt.PVNRT;
import pvnrt.core.data.EBSGasTracker;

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
        // TODO
    }

    @Override
    public void readSubChunkFromNBT(Chunk chunk, ExtendedBlockStorage subChunk, NBTTagCompound nbt) {
        EBSGasTracker tracker = ((EBSExt) subChunk).pvnrt$getGasTracker();

        if (tracker == null) {
            tracker = new EBSGasTracker(chunk.worldObj, chunk.xPosition, subChunk.getYLocation() >> 4, chunk.zPosition);
            ((EBSExt) subChunk).pvnrt$setGasTracker(tracker);
        }

        tracker.setData(nbt);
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
        return "Gas information will be lost.";
    }

    @Override
    public @Nullable String versionChangeMessage(String priorVersion) {
        return null;
    }
}
