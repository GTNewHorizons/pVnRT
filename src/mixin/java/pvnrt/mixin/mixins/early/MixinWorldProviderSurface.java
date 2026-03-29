package pvnrt.mixin.mixins.early;

import net.minecraft.world.WorldProviderSurface;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import pvnrt.PVNRT;
import pvnrt.gas.FixedGasList;
import pvnrt.gas.GasList;
import pvnrt.gas.WorldGasProvider;

@Mixin(WorldProviderSurface.class)
public class MixinWorldProviderSurface implements WorldGasProvider {

    @Unique
    private final FixedGasList gasses = new FixedGasList(new GasList().add(PVNRT.NITROGEN, 7f)
        .add(PVNRT.OXYGEN, 3f));

    @Override
    public FixedGasList getAtmosphericGasses() {
        return gasses;
    }
}
