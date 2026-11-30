package com.gtnewhorizons.pvnrt.client;

import net.minecraft.client.Minecraft;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.network.RegionPollutionCodec.RegionPollutionPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;

/// How polluted the air of the player's region is, as the server last reported it, and the visual effects that follow
/// from it. Effects ease towards their targets rather than jumping, since reports arrive once a second and the player
/// can cross into a cleaner region.
@EventBusSubscriber(side = Side.CLIENT)
public final class ClientPollution {

    private ClientPollution() { }

    /// Sulfur dioxide below this, in parts per million, leaves rain its usual colour. Roughly a polluted city.
    private static final double SULFUR_TINT_START = 0.2;

    /// Sulfur dioxide at or above this turns rain fully yellow.
    private static final double SULFUR_TINT_FULL = 5;

    /// The colour of fully sulfurous rain.
    private static final float TINT_RED = 1f;
    private static final float TINT_GREEN = 0.85f;
    private static final float TINT_BLUE = 0.3f;

    /// The fraction of the way to its target the tint moves each tick.
    private static final float EASING = 0.05f;

    /// Replaced by the network thread, read by the client thread.
    private static volatile @Nullable RegionPollutionPacket latest;

    private static float rainTint;

    public static void update(@NotNull RegionPollutionPacket packet) {
        latest = packet;
    }

    /// Parts per million of `gas` above clean air in the player's region, or 0 if unknown.
    public static float getPpm(@NotNull Gas gas) {
        RegionPollutionPacket packet = latest;
        Minecraft mc = Minecraft.getMinecraft();

        if (packet == null || mc.theWorld == null || packet.dimension() != mc.theWorld.provider.dimensionId) return 0;

        return packet.ppm().getFloat(gas);
    }

    /// Multiplies rain's colour channels: white for clean air, shading towards sulfurous yellow as sulfur dioxide builds
    /// up. Returns the factor for one channel: 0 red, 1 green, 2 blue.
    public static float getRainTint(int channel) {
        float target = channel == 0 ? TINT_RED : channel == 1 ? TINT_GREEN : TINT_BLUE;

        return 1 + (target - 1) * rainTint;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        rainTint += (getSulfurStrength() - rainTint) * EASING;
    }

    @SubscribeEvent
    public static void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        latest = null;
    }

    /// How sulfurous the air is, from 0 to 1, on a log scale between [#SULFUR_TINT_START] and [#SULFUR_TINT_FULL].
    private static float getSulfurStrength() {
        double ppm = getPpm(Gases.SULFUR_DIOXIDE);

        if (ppm <= SULFUR_TINT_START) return 0;

        double strength = Math.log(ppm / SULFUR_TINT_START) / Math.log(SULFUR_TINT_FULL / SULFUR_TINT_START);

        return (float) Math.min(strength, 1);
    }
}
