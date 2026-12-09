package com.gtnewhorizons.pvnrt.atmosphere;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.volumes.VolumeBorder;

/// One world's sky: the air that surface volumes border, and where whatever they vent goes.
///
/// Positions are section coordinates. `sectionY` may be any int, including below 0 and above 15, so this works with
/// Cubic Chunks.
///
/// Not thread safe. A world's atmosphere is only used by one thread at a time: its gas tick, or the server thread
/// while that tick isn't running.
public interface Atmosphere {

    /// The size of the mixture [#getAir] returns, in litres. Far bigger than any volume bordering it, so the sky acts as
    /// an infinite reservoir in the flow equations without special cases.
    long SKY_VOLUME = 1_000_000_000L;

    /// The air in one section of sky, with a volume of [#SKY_VOLUME]. The result has already been solved and must not
    /// be changed by callers, so it can be shared between borders and read while computing flows. The atmosphere may
    /// update it in place between gas ticks, like when pollution changes what the air is made of, so callers should
    /// keep the mixture rather than copying it.
    @NotNull GasMixture getAir(int chunkX, int sectionY, int chunkZ);

    default @NotNull GasMixture getCleanAir(int chunkX, int sectionY, int chunkZ) {
        return getAir(chunkX, sectionY, chunkZ);
    }

    /// Records what crossed a border between a volume and this section of sky this tick. `sign` is +1 if the border's
    /// positive flows go into the sky, -1 if they come out of it.
    void absorb(int chunkX, int sectionY, int chunkZ, @NotNull VolumeBorder border, int sign);

    /// Takes in gas released into this section of sky, like from a vent or a machine broken outdoors. `gas` may be kept
    /// or emptied; the caller doesn't use it again. Clean air is infinite, so by default the gas simply disappears.
    default void release(int chunkX, int sectionY, int chunkZ, @NotNull GasMixture gas) {}

    /// Called once per tick on the server thread after the world's gas tick, for atmospheres that change over time.
    default void tick(@NotNull RegionWeather weather) {}

    default long getExcess(int chunkX, int chunkZ, @NotNull Gas gas) {
        return 0;
    }

    default double getLayerMoles(int chunkX, int chunkZ) {
        return 0;
    }

    default long removeExcess(int chunkX, int chunkZ, @NotNull Gas gas, @Nonnegative long amount) {
        return 0;
    }

    default @Nullable ChunkFilter takeAirChanges() {
        return null;
    }

    @FunctionalInterface
    interface ChunkFilter {

        boolean contains(int chunkX, int chunkZ);
    }

    /// Adds this section's air to `target`, scaled to `target`'s volume.
    default void fill(@NotNull GasMixture target, int chunkX, int sectionY, int chunkZ) {
        GasMixture air = getAir(chunkX, sectionY, chunkZ);
        double scale = (double) target.getVolume() / air.getVolume();

        for (int i = 0; i < air.getSpeciesCount(); i++) {
            target.add(air.getGas(i), Math.round(air.getAmount(i) * scale), 0);
        }

        target.addEnergy(Math.round(air.getEnergy() * scale));
    }
}
