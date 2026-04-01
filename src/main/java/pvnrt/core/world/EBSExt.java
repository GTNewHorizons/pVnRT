package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;

import gnu.trove.list.array.TLongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;

public interface EBSExt {

    NBTTagCompound pvnrt$getTrackerData();
    void pvnrt$setTrackerData(NBTTagCompound data);

    EBSGasTracker pvnrt$getGasTracker();
    void pvnrt$setGasTracker(EBSGasTracker tracker);

    LongArrayList pvnrt$getPendingNeighborUpdates();
}
