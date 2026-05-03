package pvnrt.gas;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.ResourceLocation;

public class GasRegistry {

    public static final Map<ResourceLocation, IGas> GASSES = new HashMap<>();

    public static final ArrayList<IGas> GAS_LIST = new ArrayList<>();

    public static void register(IGas gas) {
        GASSES.put(gas.getId(), gas);
    }

    public static IGas getGas(ResourceLocation loc) {
        return GASSES.get(loc);
    }

    public static IGas getGas(int id) {
        return GAS_LIST.get(id);
    }

    public static void initIds() {
        // 0 = none, skip it
        GAS_LIST.add(null);
        int counter = 1;

        var gasses = new ArrayList<>(GASSES.entrySet());

        gasses.sort(Comparator.comparing(e -> e.getKey().toString()));

        for (var gas : GASSES.values()) {
            gas.setNumericId(counter++);
            GAS_LIST.add(gas);
        }
    }
}
