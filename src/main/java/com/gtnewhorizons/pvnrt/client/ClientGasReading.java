package com.gtnewhorizons.pvnrt.client;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.network.GasReadingCodec.GasReadingPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;

/// The latest gas analyzer reading the server sent.
@EventBusSubscriber(side = Side.CLIENT)
public final class ClientGasReading {

    private ClientGasReading() { }

    /// Readings older than this are ignored, so the analyzer goes blank soon after the server stops sending them.
    private static final long STALE_MILLIS = 1500;

    /// Replaced by the network thread, read by the client thread.
    private static volatile @Nullable GasReadingPacket latest;
    private static volatile long receivedAt;

    /// Replaces the reading being shown. Safe to call from the network thread.
    public static void update(@NotNull GasReadingPacket packet) {
        latest = packet;
        receivedAt = System.currentTimeMillis();
    }

    /// The latest reading, or null if there is none or it's stale. A packet holding a null reading means the player is
    /// somewhere without simulated gas.
    public static @Nullable GasReadingPacket get() {
        GasReadingPacket packet = latest;

        if (packet == null || System.currentTimeMillis() - receivedAt > STALE_MILLIS) return null;

        return packet;
    }

    @SubscribeEvent
    public static void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        latest = null;
    }
}
