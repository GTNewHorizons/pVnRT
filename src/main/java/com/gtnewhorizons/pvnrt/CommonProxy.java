package com.gtnewhorizons.pvnrt;

import com.falsepattern.chunk.api.DataManager;
import com.falsepattern.chunk.api.DataRegistry;
import com.gtnewhorizons.pvnrt.command.GasCommand;
import com.gtnewhorizons.pvnrt.devtools.DevBlocks;
import com.gtnewhorizons.pvnrt.network.NetworkChannel;
import com.gtnewhorizons.pvnrt.volumes.GasVolumeDataManager;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;

public class CommonProxy {

    public void preInit(FMLPreInitializationEvent event) {
        Gases.init();
        PVnRTItems.init();

        if (DevEnvironment.IS_DEV) {
            DevBlocks.init();
        }
        NetworkChannel.init();
    }

    public void init(FMLInitializationEvent event) {
        DataRegistry.registerDataManager(new GasVolumeDataManager(), 0);
    }

    public void postInit(FMLPostInitializationEvent event) {}

    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new GasCommand());
    }
}
