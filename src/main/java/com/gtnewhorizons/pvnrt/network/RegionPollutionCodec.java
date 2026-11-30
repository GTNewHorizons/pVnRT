package com.gtnewhorizons.pvnrt.network;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.GasRegistry;
import com.gtnewhorizons.pvnrt.client.ClientPollution;
import com.gtnewhorizons.pvnrt.network.RegionPollutionCodec.RegionPollutionPacket;
import com.gtnewhorizons.pvnrt.registry.IRegistryKey;
import com.gtnewhorizons.pvnrt.registry.ObjectName;

import cpw.mods.fml.common.FMLCommonHandler;
import io.netty.channel.ChannelHandlerContext;
import it.unimi.dsi.fastutil.objects.Reference2FloatOpenHashMap;

/// Sends a player how polluted their region's air is. Each packet replaces the previous one.
public class RegionPollutionCodec implements PacketCodec<RegionPollutionPacket> {

    /// @param ppm Parts per million of each gas above clean air, negative for gases used up. Gases with no noticeable
    ///            excess are left out.
    public record RegionPollutionPacket(int dimension, @NotNull Reference2FloatOpenHashMap<Gas> ppm)
        implements PVnRTPacket {

        @Override
        public PVnRTPacketType packetType() {
            return PVnRTPacketType.RegionPollution;
        }
    }

    @Override
    public RegionPollutionPacket decode(ChannelHandlerContext context, PVnRTPacketBuffer buf) {
        int dimension = buf.readInt();
        int count = buf.readVarIntFromBuffer();
        Reference2FloatOpenHashMap<Gas> ppm = new Reference2FloatOpenHashMap<>();

        for (int i = 0; i < count; i++) {
            ObjectName id = ObjectName.parse(buf.readStringFromBuffer(256));
            float value = buf.readFloat();
            IRegistryKey<Gas> key = id == null ? null : GasRegistry.INSTANCE.getKey(id);

            if (key != null) {
                ppm.put(key.getObject(), value);
            }
        }

        return new RegionPollutionPacket(dimension, ppm);
    }

    @Override
    public void encode(ChannelHandlerContext context, RegionPollutionPacket packet, PVnRTPacketBuffer buf) {
        buf.writeInt(packet.dimension());
        buf.writeVarIntToBuffer(packet.ppm().size());

        for (var entry : packet.ppm().reference2FloatEntrySet()) {
            buf.writeStringToBuffer(entry.getKey().getId().toString());
            buf.writeFloat(entry.getFloatValue());
        }
    }

    @Override
    public void process(ChannelHandlerContext ctx, RegionPollutionPacket packet) {
        if (FMLCommonHandler.instance().getEffectiveSide().isClient()) {
            ClientPollution.update(packet);
        }
    }
}
