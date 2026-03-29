package pvnrt.networking;

import java.util.function.Consumer;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.INetHandler;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.util.ResourceLocation;

import org.jetbrains.annotations.ApiStatus.Internal;

import com.github.bsideup.jabel.Desugar;
import cpw.mods.fml.relauncher.Side;
import pvnrt.PVNRT;
import pvnrt.networking.PVNRTAction.ActionPacket;

public class PVNRTAction extends PVNRTPacketEncoder<ActionPacket> {

    @Desugar
    public record ActionPacket(ResourceLocation id) implements PVNRTPacket {
        @Override
        public ResourceLocation getPacketID() {
            return id;
        }
    }

    public final ResourceLocation id;
    private final Consumer<EntityPlayer> callback;
    private final Side receiver;

    private final ActionPacket packet;

    private PVNRTAction(ResourceLocation id, Consumer<EntityPlayer> callback, Side receiver) {
        this.id = id;
        this.callback = callback;
        this.receiver = receiver;

        this.packet = new ActionPacket(id);

        PVNRTNetwork.CHANNEL.registerPacketEncoder(id, this);
    }

    public static PVNRTAction client(ResourceLocation id, Consumer<EntityPlayer> callback) {
        return new PVNRTAction(id, callback, Side.CLIENT);
    }

    public static PVNRTAction server(ResourceLocation id, Consumer<EntityPlayerMP> callback) {
        return new PVNRTAction(id, player -> callback.accept((EntityPlayerMP) player), Side.SERVER);
    }

    @Internal
    public static PVNRTAction client(String id, Consumer<EntityPlayer> callback) {
        return new PVNRTAction(new ResourceLocation(PVNRT.MODID, id), callback, Side.CLIENT);
    }

    @Internal
    public static PVNRTAction server(String id, Consumer<EntityPlayerMP> callback) {
        return new PVNRTAction(new ResourceLocation(PVNRT.MODID, id), player -> callback.accept((EntityPlayerMP) player), Side.SERVER);
    }

    public ActionPacket createPacket() {
        return packet;
    }

    public void sendToServer() {
        PVNRTNetwork.CHANNEL.sendToServer(createPacket());
    }

    public void sendToPlayer(EntityPlayerMP player) {
        PVNRTNetwork.CHANNEL.sendToPlayer(createPacket(), player);
    }

    @Override
    public ResourceLocation getPacketID() {
        return id;
    }

    @Override
    public void writePacket(PVNRTPacketBuffer buffer, ActionPacket packet) {

    }

    @Override
    public ActionPacket readPacket(PVNRTPacketBuffer buffer) {
        return new ActionPacket(id);
    }

    private EntityPlayer player;

    @Override
    public void setINetHandler(INetHandler handler, ActionPacket packet) {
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
    public void process(ActionPacket packet) {
        boolean shouldBeClient = this.receiver == Side.CLIENT;
        boolean isClient = player != null && player.worldObj.isRemote;

        if (shouldBeClient == isClient) {
            callback.accept(player);
        } else {
            PVNRT.LOG.warn("Not running callback for packet {} (should be client: {}, is client: {}, player: {})", id, shouldBeClient, isClient, player);
        }
    }
}
