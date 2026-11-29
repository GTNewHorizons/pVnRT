
package com.gtnewhorizons.pvnrt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

import com.gtnewhorizon.gtnhmixins.IEarlyMixinLoader;
import com.gtnewhorizon.gtnhmixins.builders.IMixins;
import com.gtnewhorizons.pvnrt.mixins.AutoMixins;
import com.gtnewhorizons.pvnrt.mixins.Mixins;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;

// this needs to be in separate package because the package with the coremod is added to transformer exclusions
// and we need mixins to still be transformed for runtime deobfuscation
@ParametersAreNonnullByDefault
// the mcVersion value is inlined at compile time, so this MC version check may still fail
@IFMLLoadingPlugin.SortingIndex(value = 5000)
@IFMLLoadingPlugin.MCVersion("1.7.10")
public class PVnRTCore implements IFMLLoadingPlugin, IEarlyMixinLoader {

    @Override
    public String[] getASMTransformerClass() {
        return new String[] {};
    }

    @Nullable
    @Override
    public String getModContainerClass() {
        return null;
    }

    @Nullable
    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {}

    @Nullable
    @Override
    public String getAccessTransformerClass() {
        return null;
    }

    @Override
    public String getMixinConfig() {
        return "mixins.pvnrt.early.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedCoreMods) {
        List<String> mixins = new ArrayList<>(IMixins.getEarlyMixins(Mixins.class, loadedCoreMods));
        mixins.addAll(IMixins.getEarlyMixins(AutoMixins.class, loadedCoreMods));
        return mixins;
    }
}
