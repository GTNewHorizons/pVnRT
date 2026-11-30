package com.gtnewhorizons.pvnrt.mixins.late;

import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.Tessellator;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

import com.gtnewhorizons.pvnrt.client.ClientPollution;
import com.gtnewhorizons.pvnrt.mixins.AutoMixin;
import com.gtnewhorizons.pvnrt.mixins.MixinSide;
import com.gtnewhorizons.pvnrt.mixins.Mod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/// Tints rain towards yellow in sulfurous air when Angelica draws the weather, which it does instead of
/// `EntityRenderer.renderRainSnow`. See [com.gtnewhorizons.pvnrt.mixins.early.MixinEntityRenderer_SulfurRain] for the
/// vanilla renderer.
///
/// Angelica has two paths: instanced, where each rain column's colour is passed to its batch (rebuilt about once a
/// second, which suits a tint that eases slowly anyway), and a tessellator fallback like vanilla's, where rain's colour is
/// the first one set. Snow is left alone in both.
@Mixin(targets = "com.gtnewhorizons.angelica.render.WeatherRenderer", remap = false)
@AutoMixin(description = "Tints Angelica's rain yellow in sulfurous air", side = MixinSide.CLIENT,
    requiredMods = Mod.Angelica)
public abstract class MixinAngelicaWeatherRenderer_SulfurRain {

    /// The batch's colour arguments: red, green, blue.
    private static final int RED = 11;

    @ModifyArgs(
        method = "writeColumns",
        remap = false,
        at = @At(
            value = "INVOKE",
            target = "Lcom/gtnewhorizons/angelica/render/WeatherRenderer$WeatherBatch;put(IIFFFFFFIIFFFFF)V",
            remap = false))
    private static void pvnrt$tintRainColumns(Args args, WorldClient world, boolean wantRain) {
        if (!wantRain) return;

        for (int channel = 0; channel < 3; channel++) {
            args.set(RED + channel, (float) args.get(RED + channel) * ClientPollution.getRainTint(channel));
        }
    }

    @WrapOperation(
        method = "renderTessellator",
        remap = false,
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;setColorRGBA_F(FFFF)V",
            ordinal = 0,
            remap = true))
    private static void pvnrt$tintRain(Tessellator tessellator, float red, float green, float blue, float alpha,
                                       Operation<Void> original) {
        original.call(tessellator, red * ClientPollution.getRainTint(0), green * ClientPollution.getRainTint(1),
            blue * ClientPollution.getRainTint(2), alpha);
    }
}
