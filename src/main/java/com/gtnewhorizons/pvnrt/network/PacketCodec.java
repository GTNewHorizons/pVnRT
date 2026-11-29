package com.gtnewhorizons.pvnrt.network;

import io.netty.channel.ChannelHandlerContext;

public interface PacketCodec<P extends PVnRTPacket> {

    P decode(ChannelHandlerContext context, PVnRTPacketBuffer buf);

    void encode(ChannelHandlerContext context, P packet, PVnRTPacketBuffer buf);

    void process(ChannelHandlerContext ctx, P packet);

}
