package com.gtnewhorizons.pvnrt.mixins.early;

import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.Tessellator;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.gtnewhorizons.pvnrt.client.ClientPollution;
import com.gtnewhorizons.pvnrt.mixins.AutoMixin;
import com.gtnewhorizons.pvnrt.mixins.MixinSide;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/// Tints rain towards yellow when the air is full of sulfur dioxide. Only the rain colour is changed; snow keeps its own.
@Mixin(EntityRenderer.class)
@AutoMixin(description = "Tints rain yellow in sulfurous air", side = MixinSide.CLIENT)
public abstract class MixinEntityRenderer_SulfurRain {

    @WrapOperation(
        method = "renderRainSnow",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Tessellator;setColorRGBA_F(FFFF)V",
            ordinal = 0))
    private void pvnrt$tintRain(Tessellator tessellator, float red, float green, float blue, float alpha,
                                Operation<Void> original) {
        original.call(tessellator, red * ClientPollution.getRainTint(0), green * ClientPollution.getRainTint(1),
            blue * ClientPollution.getRainTint(2), alpha);
    }
}
