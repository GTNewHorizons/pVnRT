package pvnrt.core.world;

import net.minecraft.nbt.NBTTagCompound;

import gnu.trove.list.array.TLongArrayList;
import pvnrt.core.data.EBSGasTracker;

public interface EBSExt {

    NBTTagCompound pvnrt$getTrackerData();
    void pvnrt$setTrackerData(NBTTagCompound data);

    EBSGasTracker pvnrt$getGasTracker();
    void pvnrt$setGasTracker(EBSGasTracker tracker);

    TLongArrayList pvnrt$getPendingNeighborUpdates();
}
