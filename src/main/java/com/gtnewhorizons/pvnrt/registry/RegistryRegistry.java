package com.gtnewhorizons.pvnrt.registry;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.stream.Collectors;

import com.gtnewhorizons.pvnrt.PVnRT;

import it.unimi.dsi.fastutil.objects.ObjectIntPair;

public class RegistryRegistry extends StandardRegistry<IRegistry> {

    public static final RegistryRegistry INSTANCE = new RegistryRegistry();

    static {
        INSTANCE.register();
    }

    private RegistryRegistry() {
        super(new ObjectName(PVnRT.MODID, "registries"));
    }

    public Map<ObjectName, List<ObjectIntPair<ObjectName>>> getIdsForSync() {
        Map<ObjectName, List<ObjectIntPair<ObjectName>>> out = new HashMap<>();

        for (var e : this.objects.entrySet()) {
            //noinspection unchecked
            out.put(e.getKey(), e.getValue().getObject().getIds());
        }

        return out;
    }
}
