package pvnrt.core.world;

import it.unimi.dsi.fastutil.longs.LongArrayList;

public interface EBSExt {

    byte[] pvnrt$getTrackerData();
    void pvnrt$setTrackerData(byte[] data);

    EBSGasTracker pvnrt$getGasTracker();
    void pvnrt$setGasTracker(EBSGasTracker tracker);

    LongArrayList pvnrt$getPendingNeighborUpdates();
}
