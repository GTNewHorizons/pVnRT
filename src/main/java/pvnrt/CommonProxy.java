package pvnrt;

import net.minecraft.entity.player.EntityPlayer;

import com.falsepattern.chunk.api.DataRegistry;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.registry.GameRegistry;
import pvnrt.block.BlockFan;
import pvnrt.core.world.GasDataManager;
import pvnrt.gas.GasRegistry;
import pvnrt.item.ItemAtmoScanner;
import pvnrt.item.ItemGasDebugger;
import pvnrt.networking.PVNRTNetwork;
import pvnrt.rust.NativeGasSimulator;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        NativeGasSimulator.init();

        Config.synchronizeConfiguration(event.getSuggestedConfigurationFile());

        PVNRTNetwork.init();

        GameRegistry.registerItem(new ItemAtmoScanner(), "atmoscanner");
        GameRegistry.registerItem(new ItemGasDebugger(), "gasdebugger");

        GameRegistry.registerBlock(BlockFan.FAN, "fan");
    }

    public void init(FMLInitializationEvent event) {
        DataRegistry.registerDataManager(new GasDataManager(), 0);
    }

    public void postInit(FMLPostInitializationEvent event) {
        GasRegistry.initIds();
    }

    public void serverStarting(FMLServerStartingEvent event) {}

    public EntityPlayer getThePlayer() {
        return null;
    }
}
