package com.gtnewhorizons.pvnrt.atmosphere;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.network.NetworkChannel;
import com.gtnewhorizons.pvnrt.network.RegionPollutionCodec.RegionPollutionPacket;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;
import com.gtnewhorizons.pvnrt.volumes.VolumeTicker;

import it.unimi.dsi.fastutil.objects.Reference2FloatOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongMap;

/// Sends each player how polluted their region's air is, for effects like tinted rain.
public final class PollutionSync {

    private PollutionSync() { }

    /// Ticks between updates.
    public static final int SYNC_INTERVAL = 20;

    /// Excesses smaller than this, in parts per million, aren't sent.
    public static final double MIN_PPM = 0.001;

    /// Assumption: called on the server thread, outside the gas tick.
    public static void onServerTick(@NotNull WorldServer world, int tickCounter) {
        if (tickCounter % SYNC_INTERVAL != 0) return;
        if (!(VolumeTicker.get(world).getState().atmosphere instanceof PollutedAtmosphere atmosphere)) return;

        for (EntityPlayer entity : world.playerEntities) {
            if (!(entity instanceof EntityPlayerMP player)) continue;

            PollutionRegion region = atmosphere.getPollution(MathHelper.floor_double(player.posX) >> 4,
                MathHelper.floor_double(player.posZ) >> 4);

            NetworkChannel.CHANNEL.sendToPlayer(
                new RegionPollutionPacket(world.provider.dimensionId, toPpm(atmosphere, region)), player);
        }
    }

    private static Reference2FloatOpenHashMap<Gas> toPpm(PollutedAtmosphere atmosphere, PollutionRegion region) {
        Reference2FloatOpenHashMap<Gas> ppm = new Reference2FloatOpenHashMap<>();

        if (region == null) return ppm;

        for (Reference2LongMap.Entry<Gas> entry : region.getExcesses().reference2LongEntrySet()) {
            double value = GasUnits.toMoles(entry.getLongValue()) / atmosphere.getLayerMoles() * 1e6;

            if (Math.abs(value) >= MIN_PPM) {
                ppm.put(entry.getKey(), (float) value);
            }
        }

        return ppm;
    }
}
