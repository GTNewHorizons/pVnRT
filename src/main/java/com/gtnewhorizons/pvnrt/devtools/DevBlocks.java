package com.gtnewhorizons.pvnrt.devtools;

import com.gtnewhorizons.pvnrt.PVnRT;

import cpw.mods.fml.common.registry.GameRegistry;

/// Blocks for trying the gas API in game. Only registered in development environments; see
/// [com.gtnewhorizons.pvnrt.DevEnvironment].
public final class DevBlocks {

    private DevBlocks() { }

    public static BlockTestPipe TEST_PIPE;
    public static BlockTestFan TEST_FAN;

    /// Requirement: called once, during pre-init, in a development environment.
    public static void init() {
        TEST_PIPE = new BlockTestPipe();
        TEST_FAN = new BlockTestFan();

        GameRegistry.registerBlock(TEST_PIPE, "test_pipe");
        GameRegistry.registerBlock(TEST_FAN, "test_fan");

        GameRegistry.registerTileEntity(TileTestPipe.class, PVnRT.MODID + ":test_pipe");
        GameRegistry.registerTileEntity(TileTestFan.class, PVnRT.MODID + ":test_fan");
    }
}
