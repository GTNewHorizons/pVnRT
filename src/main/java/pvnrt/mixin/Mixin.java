package pvnrt.mixin;

import javax.annotation.Nonnull;

import com.gtnewhorizon.gtnhmixins.builders.IMixins;
import com.gtnewhorizon.gtnhmixins.builders.MixinBuilder;

public enum Mixin implements IMixins {

    WorldGasMixins(
        new MixinBuilder("Implement WorldGasProvider on the vanilla worlds")
            .addCommonMixins("MixinWorldProviderSurface")
            .setPhase(Phase.EARLY)),
    Ext(
        new MixinBuilder("Implement various Ext interfaces on vanilla object")
            .addCommonMixins("MixinWorld", "MixinExtendedBlockStorage")
            .setPhase(Phase.EARLY)),
    PlayerTick(
        new MixinBuilder("Hook into player tick")
            .addCommonMixins("MixinEntityPlayerMP")
            .setPhase(Phase.EARLY)),
    ;

    private final MixinBuilder builder;

    Mixin(MixinBuilder builder) {
        this.builder = builder;
    }

    @Nonnull
    @Override
    public MixinBuilder getBuilder() {
        return this.builder;
    }
}
