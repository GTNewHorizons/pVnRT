package pvnrt.networking;

import java.util.function.BiConsumer;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.WorldServer;

import org.jetbrains.annotations.ApiStatus.Internal;

import com.github.bsideup.jabel.Desugar;
import cpw.mods.fml.relauncher.Side;
import pvnrt.PVNRT;
import pvnrt.networking.PVNRTActionWithPayload.ActionPacketWithPayload;
import pvnrt.networking.PVNRTPacketBuffer.Decoder;
import pvnrt.networking.PVNRTPacketBuffer.Encoder;

public class PVNRTActionWithPayload<T> extends PVNRTPacketEncoder<ActionPacketWithPayload<T>> {

    @Desugar
    public record ActionPacketWithPayload<T>(ResourceLocation id, T payload) implements
        PVNRTPacket {
        @Override
        public ResourceLocation getPacketID() {
            return id;
        }
    }

    public final ResourceLocation id;
    private final BiConsumer<EntityPlayer, T> callback;
    private final Side receiver;
    private final Encoder<T> encoder;
    private final Decoder<T> decoder;

    private PVNRTActionWithPayload(ResourceLocation id, BiConsumer<EntityPlayer, T> callback, Side receiver, Encoder<T> encoder, Decoder<T> decoder) {
        this.id = id;
        this.callback = callback;
        this.receiver = receiver;
        this.encoder = encoder;
        this.decoder = decoder;

        PVNRTNetwork.CHANNEL.registerPacketEncoder(id, this);
    }

    public static <T> PVNRTActionWithPayload<T> client(ResourceLocation id, BiConsumer<EntityPlayer, T> callback, Encoder<T> encoder, Decoder<T> decoder) {
        return new PVNRTActionWithPayload<>(id, callback, Side.CLIENT, encoder, decoder);
    }

    public static <T> PVNRTActionWithPayload<T> server(ResourceLocation id, BiConsumer<EntityPlayerMP, T> callback, Encoder<T> encoder, Decoder<T> decoder) {
        return new PVNRTActionWithPayload<>(id, (player, value) -> callback.accept((EntityPlayerMP) player, value), Side.SERVER, encoder, decoder);
    }

    @Internal
    public static <T> PVNRTActionWithPayload<T> client(String id, BiConsumer<EntityPlayer, T> callback, Encoder<T> encoder, Decoder<T> decoder) {
        return new PVNRTActionWithPayload<>(new ResourceLocation(PVNRT.MODID, id), callback, Side.CLIENT, encoder, decoder);
    }

    @Internal
    public static <T> PVNRTActionWithPayload<T> server(String id, BiConsumer<EntityPlayerMP, T> callback, Encoder<T> encoder, Decoder<T> decoder) {
        return new PVNRTActionWithPayload<>(new ResourceLocation(PVNRT.MODID, id), (player, value) -> callback.accept((EntityPlayerMP) player, value), Side.SERVER, encoder, decoder);
    }

    public ActionPacketWithPayload<T> createPacket(T payload) {
        return new ActionPacketWithPayload<>(id, payload);
    }

    public void sendToServer(T payload) {
        PVNRTNetwork.CHANNEL.sendToServer(createPacket(payload));
    }

    public void sendToPlayer(EntityPlayerMP player, T payload) {
        PVNRTNetwork.CHANNEL.sendToPlayer(createPacket(payload), player);
    }

    public void sendToPlayersWatching(WorldServer world, T payload, int chunkX, int chunkZ) {
        PVNRTNetwork.CHANNEL.sendToPlayersWatching(world, createPacket(payload), chunkX, chunkZ);
    }

    @Override
    public ResourceLocation getPacketID() {
        return id;
    }

    @Override
    public void writePacket(PVNRTPacketBuffer buffer, ActionPacketWithPayload<T> packet) {
        encoder.encode(packet.payload, buffer);
    }

    @Override
    public ActionPacketWithPayload<T> readPacket(PVNRTPacketBuffer buffer) {
        return new ActionPacketWithPayload<>(id, decoder.decode(buffer));
    }

    private EntityPlayer player;

    @Override
    public void setINetHandler(INetHandler handler, ActionPacketWithPayload<T> packet) {
        player = null;

        if (handler instanceof NetHandlerPlayServer server) {
            if (receiver != Side.SERVER) {
                PVNRT.LOG.error("Handling server->client action on server: this packet should only be sent to the client from the server ({})", id);
                return;
            }

            player = server.playerEntity;
        } else if (handler instanceof NetHandlerPlayClient) {
            if (receiver != Side.CLIENT) {
                PVNRT.LOG.error("Handling client->server action on client: this packet should only be sent to the server from the client ({})", id);
                return;
            }

            player = PVNRT.proxy.getThePlayer();
        }
    }

    @Override
    public void process(ActionPacketWithPayload<T> packet) {
        boolean shouldBeClient = this.receiver == Side.CLIENT;
        boolean isClient = player != null && player.worldObj.isRemote;

        if (shouldBeClient == isClient) {
            callback.accept(player, packet.payload);
        } else {
            PVNRT.LOG.warn("Not running callback for packet {} (should be client: {}, is client: {}, player: {})", id, shouldBeClient, isClient, player);
        }
    }
}
