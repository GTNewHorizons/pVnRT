package com.gtnewhorizons.pvnrt.exposure;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.BlockStem;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.volumes.VolumeTicker;

final class AcidRain {

    static final int INTERVAL = 100;

    private static final double CERTAIN_DAMAGE = 10;

    private AcidRain() {}

    static void tick(WorldServer world) {
        if (!world.isRaining()) return;

        Atmosphere atmosphere = VolumeTicker.get(world).getState().atmosphere;

        for (Object loaded : world.theChunkProviderServer.loadedChunks) {
            Chunk chunk = (Chunk) loaded;
            int x = chunk.xPosition * 16 + world.rand.nextInt(16);
            int z = chunk.zPosition * 16 + world.rand.nextInt(16);
            int y = world.getPrecipitationHeight(x, z);

            if (!world.canLightningStrikeAt(x, y, z)) continue;

            double ppm = ExposureHandler.skySulfurDioxidePpm(atmosphere, x, y, z);

            if (ppm < ExposureLimits.ACID_RAIN_PPM) continue;
            if (world.rand.nextDouble() * CERTAIN_DAMAGE * ExposureLimits.ACID_RAIN_PPM > ppm) continue;

            setBack(world, x, y, z);
        }
    }

    private static void setBack(WorldServer world, int x, int y, int z) {
        Block block = world.getBlock(x, y, z);

        if (!(block instanceof BlockCrops) && !(block instanceof BlockStem)) return;

        int stage = world.getBlockMetadata(x, y, z);

        if (stage > 0) {
            world.setBlockMetadataWithNotify(x, y, z, stage - 1, 2);
        }
    }
}
