package pvnrt.gas;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.ResourceLocation;

public class GasRegistry {

    private static final Map<ResourceLocation, IGas> GASSES = new HashMap<>();

    public static void register(IGas gas) {
        GASSES.put(gas.getId(), gas);
    }

    public static IGas getGas(ResourceLocation loc) {
        return GASSES.get(loc);
    }
}
