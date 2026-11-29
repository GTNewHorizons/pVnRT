package com.gtnewhorizons.pvnrt;

import com.gtnewhorizons.pvnrt.readout.ItemGasAnalyzer;

import cpw.mods.fml.common.registry.GameRegistry;

/// This mod's items.
public final class PVnRTItems {

    private PVnRTItems() { }

    public static ItemGasAnalyzer GAS_ANALYZER;

    /// Requirement: called once, during pre-init.
    public static void init() {
        GAS_ANALYZER = new ItemGasAnalyzer();

        GameRegistry.registerItem(GAS_ANALYZER, "gas_analyzer");
    }
}
