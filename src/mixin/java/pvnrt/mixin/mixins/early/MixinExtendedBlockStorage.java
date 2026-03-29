package pvnrt.mixin.mixins.early;

import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import pvnrt.core.data.EBSGasTracker;
import pvnrt.core.world.EBSExt;

@Mixin(ExtendedBlockStorage.class)
public class MixinExtendedBlockStorage implements EBSExt {

    @Unique
    private EBSGasTracker pvnrt$tracker;

    @Override
    public EBSGasTracker pvnrt$getGasTracker() {
        return pvnrt$tracker;
    }

    @Override
    public void pvnrt$setGasTracker(EBSGasTracker tracker) {
        pvnrt$tracker = tracker;
    }
}
