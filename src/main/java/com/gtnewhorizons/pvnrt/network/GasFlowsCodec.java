package com.gtnewhorizons.pvnrt.network;

import com.gtnewhorizons.pvnrt.client.ClientGasFlows;
import com.gtnewhorizons.pvnrt.flow.VisibleFlow;
import com.gtnewhorizons.pvnrt.flow.VisibleHole;
import com.gtnewhorizons.pvnrt.network.GasFlowsCodec.GasFlowsPacket;
import com.gtnewhorizons.pvnrt.volumes.SectionPos;

import cpw.mods.fml.common.FMLCommonHandler;
import io.netty.channel.ChannelHandlerContext;

/// Sends a player the gas flows near them. Each packet replaces the previous one.
public class GasFlowsCodec implements PacketCodec<GasFlowsPacket> {

    private static final VisibleFlow[] NO_FLOWS = new VisibleFlow[0];
    private static final VisibleHole[] NO_HOLES = new VisibleHole[0];

    public record GasFlowsPacket(int dimension, VisibleFlow[] flows, VisibleHole[] holes) implements PVnRTPacket {

        @Override
        public PVnRTPacketType packetType() {
            return PVnRTPacketType.GasFlows;
        }
    }

    @Override
    public GasFlowsPacket decode(ChannelHandlerContext context, PVnRTPacketBuffer buf) {
        int dimension = buf.readInt();

        VisibleFlow[] flows = buf.readArray(NO_FLOWS, GasFlowsCodec::readFlow);

        return new GasFlowsPacket(dimension, flows, buf.readArray(NO_HOLES, GasFlowsCodec::readHole));
    }

    @Override
    public void encode(ChannelHandlerContext context, GasFlowsPacket packet, PVnRTPacketBuffer buf) {
        buf.writeInt(packet.dimension());
        buf.writeArray(packet.flows(), GasFlowsCodec::writeFlow);
        buf.writeArray(packet.holes(), GasFlowsCodec::writeHole);
    }

    @Override
    public void process(ChannelHandlerContext ctx, GasFlowsPacket packet) {
        if (FMLCommonHandler.instance().getEffectiveSide().isClient()) {
            ClientGasFlows.update(packet);
        }
    }

    private static void writeFlow(PVnRTPacketBuffer buf, VisibleFlow flow) {
        buf.writeInt(flow.position().chunkX());
        buf.writeInt(flow.position().sectionY());
        buf.writeInt(flow.position().chunkZ());
        buf.writeByte(flow.side());

        for (long word : flow.faces()) {
            buf.writeLong(word);
        }

        buf.writeFloat(flow.velocity());
        buf.writeInt(flow.color());
    }

    private static void writeHole(PVnRTPacketBuffer buf, VisibleHole hole) {
        buf.writeInt(hole.x());
        buf.writeInt(hole.y());
        buf.writeInt(hole.z());
        buf.writeByte(hole.side());
        buf.writeFloat(hole.velocity());
        buf.writeInt(hole.color());
    }

    private static VisibleHole readHole(PVnRTPacketBuffer buf) {
        return new VisibleHole(buf.readInt(), buf.readInt(), buf.readInt(), buf.readByte(), buf.readFloat(),
            buf.readInt());
    }

    private static VisibleFlow readFlow(PVnRTPacketBuffer buf) {
        SectionPos position = new SectionPos(buf.readInt(), buf.readInt(), buf.readInt());
        int side = buf.readByte();
        long[] faces = { buf.readLong(), buf.readLong(), buf.readLong(), buf.readLong() };

        return new VisibleFlow(position, side, faces, buf.readFloat(), buf.readInt());
    }
}
