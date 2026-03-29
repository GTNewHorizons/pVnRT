package pvnrt.mixin.mixins.early;

import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import pvnrt.core.world.GasManager;
import pvnrt.core.world.WorldExt;

@Mixin(World.class)
public class MixinWorld implements WorldExt {

    @Unique
    private GasManager pvnrt$manager;

    @Override
    public GasManager pvnrt$getGasManager() {
        return pvnrt$manager;
    }

    @Override
    public void pvnrt$setGasManager(GasManager manager) {
        pvnrt$manager = manager;
    }
}
