package com.gtnewhorizons.pvnrt.atmosphere;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.world.World;

import org.jetbrains.annotations.NotNull;

/// Each world's [Atmosphere]: clean air chosen by dimension, with pollution tracked on the server.
public final class Atmospheres {

    private Atmospheres() { }

    /// Weak keys, so an atmosphere is dropped with its world. Synchronized because client and server worlds can look up
    /// their atmospheres on different threads in singleplayer. Atmospheres must not reference their world.
    private static final Map<World, Atmosphere> ATMOSPHERES = Collections.synchronizedMap(new WeakHashMap<>());

    public static @NotNull Atmosphere get(@NotNull World world) {
        return ATMOSPHERES.computeIfAbsent(world, w -> {
            BaselineAtmosphere clean = switch (w.provider.dimensionId) {
                case 0 -> BaselineAtmosphere.earth();
                case -1 -> BaselineAtmosphere.the_nether();
                case 1 -> BaselineAtmosphere.the_end();
                default -> BaselineAtmosphere.earth();
            };

            return w.isRemote ? clean : new PollutedAtmosphere(clean, PollutionData.get(w));
        });
    }
}
