package com.gtnewhorizons.pvnrt.atmosphere;

import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;

import org.jetbrains.annotations.NotNull;

/// Whether it's raining over a region of [PollutedAtmosphere#REGION_CHUNKS] by [PollutedAtmosphere#REGION_CHUNKS]
/// chunks. Passed to [Atmosphere#tick] rather than kept, since atmospheres must not reference their world.
@FunctionalInterface
public interface RegionWeather {

    /// Never raining.
    RegionWeather DRY = (regionX, regionZ) -> false;

    boolean isRaining(int regionX, int regionZ);

    /// The world's weather: raining when the world is, and the biome at the middle of the region gets rain or snow.
    /// Deserts and other dry biomes never do. Never loads a chunk.
    static @NotNull RegionWeather of(@NotNull World world) {
        return (regionX, regionZ) -> {
            if (!world.isRaining()) return false;

            int blocks = PollutedAtmosphere.REGION_CHUNKS * 16;
            BiomeGenBase biome = world.getBiomeGenForCoords(regionX * blocks + blocks / 2,
                regionZ * blocks + blocks / 2);

            return biome.canSpawnLightningBolt() || biome.getEnableSnow();
        };
    }
}
