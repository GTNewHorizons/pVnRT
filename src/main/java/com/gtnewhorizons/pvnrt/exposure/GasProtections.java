package com.gtnewhorizons.pvnrt.exposure;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.EntityLivingBase;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.api.GasProtection;
import com.gtnewhorizons.pvnrt.api.Hazard;

public final class GasProtections {

    private static final List<GasProtection> PROTECTIONS = new ArrayList<>();

    private GasProtections() {}

    public static void register(@NotNull GasProtection protection) {
        PROTECTIONS.add(protection);
    }

    public static double get(@NotNull EntityLivingBase entity, @NotNull Hazard hazard) {
        double best = 0;

        for (GasProtection protection : PROTECTIONS) {
            best = Math.max(best, protection.getProtection(entity, hazard));
        }

        return Math.min(1, best);
    }
}
