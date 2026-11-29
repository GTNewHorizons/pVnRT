package com.gtnewhorizons.pvnrt.mixins;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;
import com.gtnewhorizon.gtnhmixins.builders.IMixins;

@LateMixin
public class PVnRTLateMixins implements ILateMixinLoader {

    @Override
    public String getMixinConfig() {
        return "mixins.pvnrt.late.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        List<String> mixins = new ArrayList<>(IMixins.getLateMixins(Mixins.class, loadedMods));
        mixins.addAll(IMixins.getLateMixins(AutoMixins.class, loadedMods));
        return mixins;
    }
}
