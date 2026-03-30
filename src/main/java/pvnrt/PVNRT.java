package pvnrt;

import net.minecraft.util.ResourceLocation;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import pvnrt.gas.IGas;
import pvnrt.gas.StandardGas;

@Mod(modid = PVNRT.MODID, version = Tags.VERSION, name = "pV=nRT", acceptedMinecraftVersions = "[1.7.10]")
public class PVNRT {

    public static final String MODID = "pvnrt";
    public static final Logger LOG = LogManager.getLogger(MODID);

    public static final IGas OXYGEN = new StandardGas(loc("oxygen"), 32.0f, 0.919f);
    public static final IGas NITROGEN = new StandardGas(loc("nitrogen"), 28.0f, 1.040f);
    public static final IGas ARGON = new StandardGas(loc("argon"), 39.948f, 0.523f);
    public static final IGas CARBON_DIOXIDE = new StandardGas(loc("carbon_dioxide"), 44.01f, 0.846f);

    public static ResourceLocation loc(String path) {
        return new ResourceLocation(MODID, path);
    }

    @SidedProxy(clientSide = "pvnrt.ClientProxy", serverSide = "pvnrt.CommonProxy")
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
    }
}
