package com.gtnewhorizons.pvnrt.mixins.early;

import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.gtnewhorizons.pvnrt.mixins.AutoMixin;
import com.gtnewhorizons.pvnrt.volumes.GasEBSExt;
import com.gtnewhorizons.pvnrt.volumes.GasSection;

@Mixin(ExtendedBlockStorage.class)
@AutoMixin(description = "Implements GasEBSExt on ExtendedBlockStorage")
public class MixinEBS_GasVolume implements GasEBSExt {

    @Unique
    private GasSection pvrnt$gasSection;

    @Override
    public void pvnrt$setGasSection(GasSection section) {
        pvrnt$gasSection = section;
    }

    @Override
    public GasSection pvnrt$getGasSection() {
        return pvrnt$gasSection;
    }
}
