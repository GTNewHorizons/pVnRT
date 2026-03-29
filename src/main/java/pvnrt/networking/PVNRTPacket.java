package pvnrt.networking;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.WorldServer;

public interface PVNRTPacket {

    ResourceLocation getPacketID();

    default void sendToServer() {
        PVNRTNetwork.CHANNEL.sendToServer(this);
    }

    default void sendToPlayer(EntityPlayerMP player) {
        PVNRTNetwork.CHANNEL.sendToPlayer(this, player);
    }

    default void sendToPlayersWatching(WorldServer world, int chunkX, int chunkZ) {
        PVNRTNetwork.CHANNEL.sendToPlayersWatching(world, this, chunkX, chunkZ);
    }
}
