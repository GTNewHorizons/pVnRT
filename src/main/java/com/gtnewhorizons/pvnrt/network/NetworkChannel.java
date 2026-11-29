package com.gtnewhorizons.pvnrt.network;

import java.util.EnumMap;
import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import cpw.mods.fml.common.network.FMLEmbeddedChannel;
import cpw.mods.fml.common.network.FMLOutboundHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.MessageToMessageCodec;
import lombok.extern.log4j.Log4j2;
import com.gtnewhorizons.pvnrt.PVnRT;

@SuppressWarnings("unused")
@ChannelHandler.Sharable
@Log4j2
public class NetworkChannel extends MessageToMessageCodec<FMLProxyPacket, PVnRTPacket> {

    private final EnumMap<Side, FMLEmbeddedChannel> channel;

    public static final NetworkChannel CHANNEL = new NetworkChannel();

    public NetworkChannel() {
        this.channel = NetworkRegistry.INSTANCE.newChannel(PVnRT.MODID, this, new HandlerShared());
    }

    public static void init() {
        // forces this class to be loaded
    }

    @Override
    protected void encode(ChannelHandlerContext context, PVnRTPacket packet, List<Object> output) {
        // FMLProxyPacket sends the whole backing array of its buffer and never releases it, so it gets a new array of
        // only the written bytes (Unpooled.copiedBuffer would allocate the copy from the pool as well); the pooled
        // buffer the packet is encoded into is released here
        ByteBuf buffer = context.alloc().buffer();
        try {
            var packetBuffer = new PVnRTPacketBuffer(buffer);

            packetBuffer.writeVarIntToBuffer(packet.packetType().ordinal());

            packet.packetType().codec.encode(context, packet, packetBuffer);

            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            output.add(
                new FMLProxyPacket(
                    Unpooled.wrappedBuffer(data),
                    context.channel()
                        .attr(NetworkRegistry.FML_CHANNEL)
                        .get()));
        } finally {
            buffer.release();
            packet.dispose();
        }
    }

    @Override
    protected void decode(ChannelHandlerContext context, FMLProxyPacket proxyPacket, List<Object> output) {
        var packetBuffer = new PVnRTPacketBuffer(proxyPacket.payload());

        output.add(PVnRTPacketType.VALUES[packetBuffer.readVarIntFromBuffer()].codec.decode(context, packetBuffer));
    }

    public void sendToPlayer(PVnRTPacket packet, EntityPlayerMP player) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.PLAYER);
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGETARGS)
            .set(player);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToAllAround(PVnRTPacket packet, NetworkRegistry.TargetPoint position) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.ALLAROUNDPOINT);
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGETARGS)
            .set(position);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToAll(PVnRTPacket packet) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.ALL);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToServer(PVnRTPacket packet) {
        this.channel.get(Side.CLIENT)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.TOSERVER);
        this.channel.get(Side.CLIENT)
            .writeAndFlush(packet);
    }

    public void sendPacketToAllPlayersInRange(World world, PVnRTPacket packet, int x, int z) {
        if (!world.isRemote) {
            for (Object tObject : world.playerEntities) {
                if (!(tObject instanceof EntityPlayerMP tPlayer)) {
                    break;
                }
                Chunk tChunk = world.getChunkFromBlockCoords(x, z);
                if (tPlayer.getServerForPlayer()
                    .getPlayerManager()
                    .isPlayerWatchingChunk(tPlayer, tChunk.xPosition, tChunk.zPosition)) {
                    sendToPlayer(packet, tPlayer);
                }
            }
        }
    }

    @Sharable
    private static class HandlerShared extends SimpleChannelInboundHandler<PVnRTPacket> {

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, PVnRTPacket packet) {
            try {
                packet.packetType().codec.process(ctx, packet);
            } finally {
                packet.dispose();
            }
        }
    }
}
