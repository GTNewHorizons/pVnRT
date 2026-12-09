package com.gtnewhorizons.pvnrt.api;

import net.minecraft.entity.EntityLivingBase;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.exposure.GasProtections;

/// How well something shields an entity from a Hazard, from 0 to 1. The best registered answer counts.
@FunctionalInterface
public interface GasProtection {

    double getProtection(@NotNull EntityLivingBase entity, @NotNull Hazard hazard);

    static void register(@NotNull GasProtection protection) {
        GasProtections.register(protection);
    }
}
