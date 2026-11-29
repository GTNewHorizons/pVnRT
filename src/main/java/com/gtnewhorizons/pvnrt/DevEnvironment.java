package com.gtnewhorizons.pvnrt;

import java.util.Map;

import net.minecraft.launchwrapper.Launch;

/// Whether this is a development environment, where extra checks and test blocks are enabled.
public final class DevEnvironment {

    private DevEnvironment() { }

    /// True when FML reports a deobfuscated environment. Also true without the launcher at all, as in unit tests.
    public static final boolean IS_DEV = isDevelopmentEnvironment();

    private static boolean isDevelopmentEnvironment() {
        Map<String, Object> blackboard = Launch.blackboard;

        return blackboard == null || Boolean.TRUE.equals(blackboard.get("fml.deobfuscatedEnvironment"));
    }
}
