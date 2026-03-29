package pvnrt.networking;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import cpw.mods.fml.common.network.FMLEmbeddedChannel;
import cpw.mods.fml.common.network.FMLOutboundHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.MessageToMessageCodec;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import pvnrt.PVNRT;

@SuppressWarnings("unused")
@ChannelHandler.Sharable
public class PVNRTNetwork extends MessageToMessageCodec<FMLProxyPacket, PVNRTPacket> {

    private final EnumMap<Side, FMLEmbeddedChannel> channel;
    private final Map<ResourceLocation, PVNRTPacketEncoder<PVNRTPacket>> encoders = new Object2ObjectOpenHashMap<>();

    public static final PVNRTNetwork CHANNEL = new PVNRTNetwork();

    private PVNRTNetwork() {
        this.channel = NetworkRegistry.INSTANCE.newChannel(PVNRT.MODID, this, new HandlerShared());
    }

    public static void init() {
        // forces this class to be loaded
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    public void registerPacketEncoder(ResourceLocation id, PVNRTPacketEncoder encoder) {
        encoders.put(id, encoder);
    }

    @Override
    protected void encode(ChannelHandlerContext context, PVNRTPacket packet, List<Object> output) {
        PVNRTPacketBuffer buffer = new PVNRTPacketBuffer(Unpooled.buffer(256));

        PVNRTPacketEncoder<PVNRTPacket> encoder = this.encoders.get(packet.getPacketID());

        buffer.writeResourceLocation(packet.getPacketID());
        encoder.writePacket(buffer, packet);

        output.add(
            new FMLProxyPacket(
                buffer,
                context.channel()
                    .attr(NetworkRegistry.FML_CHANNEL)
                    .get()));
    }

    @Override
    protected void decode(ChannelHandlerContext context, FMLProxyPacket proxyPacket, List<Object> output) {
        PVNRTPacketBuffer buffer = new PVNRTPacketBuffer(proxyPacket.payload());

        ResourceLocation loc = buffer.readResourceLocation();

        PVNRTPacketEncoder<PVNRTPacket> encoder = this.encoders.get(loc);

        PVNRTPacket packet = encoder.readPacket(buffer);

        encoder.setINetHandler(proxyPacket.handler(), packet);
        output.add(packet);
    }

    public void sendToPlayer(PVNRTPacket packet, EntityPlayerMP player) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.PLAYER);
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGETARGS)
            .set(player);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToAllAround(PVNRTPacket packet, NetworkRegistry.TargetPoint position) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.ALLAROUNDPOINT);
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGETARGS)
            .set(position);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToAll(PVNRTPacket packet) {
        this.channel.get(Side.SERVER)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.ALL);
        this.channel.get(Side.SERVER)
            .writeAndFlush(packet);
    }

    public void sendToServer(PVNRTPacket packet) {
        this.channel.get(Side.CLIENT)
            .attr(FMLOutboundHandler.FML_MESSAGETARGET)
            .set(FMLOutboundHandler.OutboundTarget.TOSERVER);
        this.channel.get(Side.CLIENT)
            .writeAndFlush(packet);
    }

    public void sendToPlayersWatching(WorldServer world, PVNRTPacket packet, int chunkX, int chunkZ) {
        for (EntityPlayer player : world.playerEntities) {
            if (world.getPlayerManager().isPlayerWatchingChunk((EntityPlayerMP) player, chunkX, chunkZ)) {
                sendToPlayer(packet, (EntityPlayerMP) player);
            }
        }
    }

    @Sharable
    private class HandlerShared extends SimpleChannelInboundHandler<PVNRTPacket> {

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, PVNRTPacket packet) {
            encoders.get(packet.getPacketID()).process(packet);
        }

        @SideOnly(Side.CLIENT)
        private World getClientWorld() {
            return Minecraft.getMinecraft().theWorld;
        }
    }
}
