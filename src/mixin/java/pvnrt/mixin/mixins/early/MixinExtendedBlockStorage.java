package pvnrt.mixin.mixins.early;

import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import pvnrt.core.world.EBSExt;
import pvnrt.core.world.EBSGasTracker;

@Mixin(ExtendedBlockStorage.class)
public class MixinExtendedBlockStorage implements EBSExt {

    @Unique
    private byte[] pvnrt$data;
    @Unique
    private EBSGasTracker pvnrt$tracker;
    @Unique
    private final LongArrayList updates = new LongArrayList();

    @Override
    public byte[] pvnrt$getTrackerData() {
        return pvnrt$data;
    }

    @Override
    public void pvnrt$setTrackerData(byte[] data) {
        pvnrt$data = data;
    }

    @Override
    public EBSGasTracker pvnrt$getGasTracker() {
        return pvnrt$tracker;
    }

    @Override
    public void pvnrt$setGasTracker(EBSGasTracker tracker) {
        pvnrt$tracker = tracker;
    }

    @Override
    public LongArrayList pvnrt$getPendingNeighborUpdates() {
        return updates;
    }
}
