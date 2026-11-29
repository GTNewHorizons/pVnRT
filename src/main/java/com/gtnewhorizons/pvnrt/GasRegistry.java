package com.gtnewhorizons.pvnrt;

import com.gtnewhorizons.pvnrt.registry.ObjectName;
import com.gtnewhorizons.pvnrt.registry.StandardRegistry;

public class GasRegistry extends StandardRegistry<Gas> {

    public static final GasRegistry INSTANCE = new GasRegistry();

    private GasRegistry() {
        super(new ObjectName(PVnRT.MODID, "gases"));
        register();
    }
}
