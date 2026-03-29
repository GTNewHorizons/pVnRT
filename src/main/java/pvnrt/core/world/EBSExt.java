package pvnrt.core.world;

import pvnrt.core.data.EBSGasTracker;

public interface EBSExt {

    EBSGasTracker pvnrt$getGasTracker();
    void pvnrt$setGasTracker(EBSGasTracker tracker);
}
