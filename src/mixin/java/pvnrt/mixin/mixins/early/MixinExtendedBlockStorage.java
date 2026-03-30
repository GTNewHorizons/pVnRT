package pvnrt.mixin.mixins.early;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import gnu.trove.list.array.TLongArrayList;
import pvnrt.core.data.EBSGasTracker;
import pvnrt.core.world.EBSExt;

@Mixin(ExtendedBlockStorage.class)
public class MixinExtendedBlockStorage implements EBSExt {

    @Unique
    private NBTTagCompound pvnrt$data;
    @Unique
    private EBSGasTracker pvnrt$tracker;
    @Unique
    private final TLongArrayList pvnrt$pendingNeighborUpdates = new TLongArrayList();

    @Override
    public NBTTagCompound pvnrt$getTrackerData() {
        return pvnrt$data;
    }

    @Override
    public void pvnrt$setTrackerData(NBTTagCompound data) {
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
    public TLongArrayList pvnrt$getPendingNeighborUpdates() {
        return pvnrt$pendingNeighborUpdates;
    }
}