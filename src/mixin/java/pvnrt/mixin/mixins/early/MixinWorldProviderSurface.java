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
    private final FixedGasList gasses = new FixedGasList(new GasList()
        .addAt(PVNRT.NITROGEN, 34.78f, 293)
        .addAt(PVNRT.OXYGEN, 8.92f, 293)
        .addAt(PVNRT.ARGON, 0.093f, 293)
        .addAt(PVNRT.CARBON_DIOXIDE, 0.04f * 0.01f, 293));

    @Override
    public FixedGasList getAtmosphericGasses() {
        return gasses;
    }
}
