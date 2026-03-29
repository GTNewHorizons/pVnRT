package pvnrt.mixin.mixins.early;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import pvnrt.core.data.EBSGasTracker;
import pvnrt.core.world.GasManager;

@Mixin(EntityPlayerMP.class)
public class MixinEntityPlayerMP {

    @Unique
    private boolean wasInWorld;
    @Unique
    private int lastEBSX;
    @Unique
    private int lastEBSY;
    @Unique
    private int lastEBSZ;

    @Unique
    private boolean waitingForTrackers = false;
    @Unique
    private final List<EBSGasTracker> watchedTrackers = new ArrayList<>();

    @Inject(method = "onUpdateEntity", at = @At("HEAD"))
    @Unique
    public void updatePlayerHook(CallbackInfo ci) {
        EntityPlayerMP self = (EntityPlayerMP) (Object) this;

        int ebsX = MathHelper.floor_double(self.posX) >> 4;
        int ebsY = MathHelper.floor_double(self.posY) >> 4;
        int ebsZ = MathHelper.floor_double(self.posZ) >> 4;

        GasManager manager = GasManager.getGasManager(self.worldObj);

        if (!wasInWorld || lastEBSX != ebsX || lastEBSY != ebsY || lastEBSZ != ebsZ || waitingForTrackers) {
            wasInWorld = true;
            lastEBSX = ebsX;
            lastEBSY = ebsY;
            lastEBSZ = ebsZ;

            for (var tracker : watchedTrackers) {
                tracker.removePlayer(self);
            }

            watchedTrackers.clear();
            waitingForTrackers = false;

            for (int cx = ebsX - 1; cx <= ebsX + 1; cx++) {
                for (int cz = ebsZ - 1; cz <= ebsZ + 1; cz++) {
                    if (!self.worldObj.getChunkProvider().chunkExists(cx, cz)) {
                        continue;
                    }

                    for (int cy = ebsY - 1; cy <= ebsY + 1; cy++) {
                        if (cy < 0 || cy >= 16) continue;

                        var tracker = manager.getTracker(cx, cy, cz);

                        if (tracker != null) {
                            watchedTrackers.add(tracker);
                        } else {
                            waitingForTrackers = true;
                        }
                    }
                }
            }

            for (var tracker : watchedTrackers) {
                tracker.addPlayer(self);
            }
        }
    }
}
