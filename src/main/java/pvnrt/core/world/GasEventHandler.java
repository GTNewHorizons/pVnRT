package pvnrt.core.world;

import net.minecraftforge.event.world.WorldEvent;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent.Phase;
import cpw.mods.fml.common.gameevent.TickEvent.WorldTickEvent;

@EventBusSubscriber
public class GasEventHandler {

    @SubscribeEvent
    public static void onWorldLoad(WorldEvent.Load event) {
        if (!event.world.isRemote) {
            ((WorldExt) event.world).pvnrt$setGasManager(new GasManager(event.world));
        }
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        if (!event.world.isRemote) {
            var manager = GasManager.getGasManager(event.world);

            if (manager != null) {
                manager.close();
            }

            ((WorldExt) event.world).pvnrt$setGasManager(null);
        }
    }

    @SubscribeEvent
    public static void onWorldTick(WorldTickEvent event) {
        if (event.phase != Phase.END) return;

        GasManager manager = ((WorldExt) event.world).pvnrt$getGasManager();
        if (manager != null) {
            manager.tick();
        }
    }
}
