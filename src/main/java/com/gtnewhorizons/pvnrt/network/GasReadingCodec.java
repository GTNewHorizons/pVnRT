package com.gtnewhorizons.pvnrt.network;

import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.GasRegistry;
import com.gtnewhorizons.pvnrt.client.ClientGasReading;
import com.gtnewhorizons.pvnrt.network.GasReadingCodec.GasReadingPacket;
import com.gtnewhorizons.pvnrt.readout.GasReading;
import com.gtnewhorizons.pvnrt.readout.GasReading.Species;

import cpw.mods.fml.common.FMLCommonHandler;
import io.netty.channel.ChannelHandlerContext;

/// Sends a player holding a gas analyzer the gas they're standing in. Each packet replaces the previous one.
public class GasReadingCodec implements PacketCodec<GasReadingPacket> {

    private static final Species[] NO_SPECIES = new Species[0];

    /// @param reading The gas at the player's feet, or null if there is no simulated gas there.
    public record GasReadingPacket(@Nullable GasReading reading) implements PVnRTPacket {

        @Override
        public PVnRTPacketType packetType() {
            return PVnRTPacketType.GasReading;
        }
    }

    @Override
    public GasReadingPacket decode(ChannelHandlerContext context, PVnRTPacketBuffer buf) {
        if (!buf.readBoolean()) return new GasReadingPacket(null);

        long volume = buf.readLong();
        double pressure = buf.readDouble();
        double temperature = buf.readDouble();

        return new GasReadingPacket(new GasReading(volume, pressure, temperature,
            buf.readArray(NO_SPECIES, GasReadingCodec::readSpecies)));
    }

    @Override
    public void encode(ChannelHandlerContext context, GasReadingPacket packet, PVnRTPacketBuffer buf) {
        GasReading reading = packet.reading();

        buf.writeBoolean(reading != null);

        if (reading == null) return;

        buf.writeLong(reading.volume());
        buf.writeDouble(reading.pressure());
        buf.writeDouble(reading.temperature());
        buf.writeArray(reading.species(), GasReadingCodec::writeSpecies);
    }

    @Override
    public void process(ChannelHandlerContext ctx, GasReadingPacket packet) {
        if (FMLCommonHandler.instance().getEffectiveSide().isClient()) {
            ClientGasReading.update(packet);
        }
    }

    private static void writeSpecies(PVnRTPacketBuffer buf, Species species) {
        buf.writeVarIntToBuffer(species.gas().getRegistryKey().getId());
        buf.writeLong(species.amount());
    }

    private static Species readSpecies(PVnRTPacketBuffer buf) {
        return new Species(GasRegistry.INSTANCE.get(buf.readVarIntFromBuffer()), buf.readLong());
    }
}
