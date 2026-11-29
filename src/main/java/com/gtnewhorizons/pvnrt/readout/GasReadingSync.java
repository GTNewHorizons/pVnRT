package com.gtnewhorizons.pvnrt.readout;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.network.GasReadingCodec.GasReadingPacket;
import com.gtnewhorizons.pvnrt.network.NetworkChannel;
import com.gtnewhorizons.pvnrt.volumes.GasVolume;
import com.gtnewhorizons.pvnrt.volumes.Sections;

/// Sends players the gas they're standing in.
///
/// Assumption: called on the server thread while no gas tick is running, so mixtures don't change while they're read.
public final class GasReadingSync {

    private GasReadingSync() { }

    /// Sends the player a reading of the voxel at their feet, or an empty reading if there's no simulated gas there.
    public static void sendReading(@NotNull EntityPlayerMP player) {
        NetworkChannel.CHANNEL.sendToPlayer(new GasReadingPacket(read(player)), player);
    }

    private static @Nullable GasReading read(EntityPlayerMP player) {
        GasVolume volume = Sections.getVolume(((WorldServer) player.worldObj).theChunkProviderServer,
            MathHelper.floor_double(player.posX),
            MathHelper.floor_double(player.boundingBox.minY),
            MathHelper.floor_double(player.posZ));

        return volume == null ? null : GasReading.of(volume.mixture);
    }
}
